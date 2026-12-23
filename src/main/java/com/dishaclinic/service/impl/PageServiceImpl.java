package com.dishaclinic.service.impl;

import com.dishaclinic.entity.Admin;
import com.dishaclinic.entity.ContentHistory;
import com.dishaclinic.entity.Page;
import com.dishaclinic.repository.AdminRepository;
import com.dishaclinic.repository.ContentHistoryRepository;
import com.dishaclinic.repository.PageRepository;
import com.dishaclinic.service.PageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class PageServiceImpl implements PageService {

    private static final Logger log = LoggerFactory.getLogger(PageServiceImpl.class);

    /** One managed page. "legal" pages (privacy, terms) have a title, intro, "last updated" line and a list of policy sections; the others have a fixed list of sections. */
    private record Def(String slug, String name, String url, boolean legal, List<String> sections) {}

    /** The five pages, in the order the admin panel lists them. Section ids are the same as in the admin panel. */
    private static final Map<String, Def> PAGES = new LinkedHashMap<>();

    static {
        add(new Def("about", "About Us", "/about-us/", false,
                List.of("header", "surgeon", "who", "edu", "mv", "why", "journey", "creds", "infra", "cta")));
        add(new Def("contact", "Contact Us", "/contact-us/", false,
                List.of("hero", "quick", "info", "form", "hours", "map", "cta")));
        add(new Def("booking", "Book Appointment", "/book-appointment/", false,
                List.of("header", "form", "success", "urgent", "hours", "bring")));
        add(new Def("privacy", "Privacy Policy", "/privacy-policy/", true, List.of()));
        add(new Def("terms", "Terms & Conditions", "/terms-and-conditions/", true, List.of()));
    }

    private static void add(Def d) {
        PAGES.put(d.slug(), d);
    }

    /** Fields that must not be empty (the same ones the admin panel marks as required): page -> section -> field. */
    private static final Map<String, Map<String, String>> REQUIRED = Map.of(
            "about", Map.of("header", "h1", "surgeon", "h2", "cta", "h2"),
            "contact", Map.of("hero", "h1a", "info", "h2", "form", "h2", "hours", "h2", "map", "h2", "cta", "h2"),
            "booking", Map.of("header", "h1"));

    private static final String HOME_SLUG = "home";
    private static final int MAX_LEGAL_SECTIONS = 60;
    private static final int MAX_TEXT_CHARS = 600_000;   // all text of one page together

    private static final String IMAGE_URL = "/uploads/pages/";
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;

    /** How many "Published" lines of one page keep their restorable copy. */
    private static final int KEEP_SNAPSHOTS = 12;

    // Rich text of the legal pages is shown as HTML on the website, so scripts and event handlers are removed when saving.
    private static final Pattern HTML_BLOCKS = Pattern.compile("<\\s*(script|style|iframe|object|embed)\\b[^>]*>.*?<\\s*/\\s*\\1\\s*>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern HTML_TAGS = Pattern.compile("<\\s*/?\\s*(script|style|iframe|object|embed|link|meta|base)\\b[^>]*>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_EVENTS = Pattern.compile("\\s+on[a-z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_JS_URLS = Pattern.compile("(href|src)(\\s*=\\s*[\"']?)\\s*(javascript|vbscript|data)\\s*:", Pattern.CASE_INSENSITIVE);

    /** Folder for uploaded files. Same setting as the profile photo (UPLOAD_DIR / app.upload-dir). */
    @Value("${app.upload-dir:uploads}")
    private String uploadDir;

    @Autowired
    private PageRepository pages;

    @Autowired
    private ContentHistoryRepository histories;

    @Autowired
    private AdminRepository admins;

    // ------------------------------------------------------------------ read

    @Override
    @Transactional(readOnly = true)
    public OverviewResponse overview() {
        return buildOverview();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse getDraft(String slug) {
        Def def = def(slug);
        return response(def, pages.findBySlug(def.slug()).orElse(null));
    }

    @Override
    @Transactional(readOnly = true)
    public PublicPage getPublished(String slug) {
        Def def = def(slug);
        Page page = pages.findBySlug(def.slug()).filter(p -> p.getPublishedContent() != null && p.getPublishedAt() != null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This page has not been published yet."));
        Map<String, Object> content = page.getPublishedContent();
        if (!def.legal()) {
            // hidden sections never reach the website
            List<Object> live = new ArrayList<>();
            if (content.get("sections") instanceof List<?> all) {
                for (Object s : all) {
                    if (s instanceof Map<?, ?> m && !Boolean.FALSE.equals(m.get("visible"))) live.add(s);
                }
            }
            Map<String, Object> copy = new LinkedHashMap<>();
            copy.put("sections", live);
            content = copy;
        }
        return new PublicPage(def.slug(), page.getPublishedAt(), content);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoryItem> history(String slug, int limit) {
        Def def = def(slug);
        return histories.findByUnitOrderByCreatedAtDescIdDesc(def.slug(), PageRequest.of(0, Math.max(1, Math.min(limit, 100)))).stream()
                .map(h -> new HistoryItem(h.getId(), h.getAction(), h.getDescription(), h.getCreatedBy(), h.getCreatedAt(),
                        h.getSnapshot() != null && !h.getSnapshot().isEmpty()))
                .toList();
    }

    // ------------------------------------------------------------------ write

    @Override
    @Transactional
    public PageResponse saveDraft(Long adminId, String slug, Map<String, Object> body) {
        Def def = def(slug);
        Map<String, Object> content = validateContent(def, body);
        Page page = pages.findBySlug(def.slug()).orElseGet(() -> {
            Page p = new Page();
            p.setSlug(def.slug());
            p.setName(def.name());
            return p;
        });
        if (!Objects.equals(page.getDraftContent(), content)) {
            page.setDraftContent(content);
            page.setDraftUpdatedAt(Instant.now());
            page = pages.save(page);
            record(adminId, def, "Draft", "Saved draft: " + def.name(), null);
        }
        page.setUnpublishedChanges(!Objects.equals(page.getDraftContent(), page.getPublishedContent()));
        return response(def, pages.save(page));
    }

    @Override
    @Transactional
    public PageResponse publish(Long adminId, String slug) {
        Def def = def(slug);
        Page page = pages.findBySlug(def.slug()).filter(p -> p.getDraftContent() != null)
                .orElseThrow(() -> bad("Nothing to publish yet. Save the page first."));
        publishPage(adminId, def, page);
        return response(def, page);
    }

    @Override
    @Transactional
    public OverviewResponse publishAll(Long adminId) {
        for (Def def : PAGES.values()) {
            pages.findBySlug(def.slug()).filter(p -> p.getDraftContent() != null).ifPresent(p -> publishPage(adminId, def, p));
        }
        return buildOverview();
    }

    @Override
    @Transactional
    public PageResponse restore(Long adminId, String slug, Long historyId) {
        Def def = def(slug);
        ContentHistory h = histories.findById(historyId).filter(x -> def.slug().equals(x.getUnit()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That version was not found."));
        if (h.getSnapshot() == null || h.getSnapshot().isEmpty()) throw bad("This version can no longer be restored.");

        Map<String, Object> content = validateContent(def, h.getSnapshot().get(0));
        Page page = pages.findBySlug(def.slug()).orElseThrow(() -> bad("Nothing to restore yet."));
        if (!Objects.equals(page.getDraftContent(), content)) {
            page.setDraftContent(content);
            page.setDraftUpdatedAt(Instant.now());
            record(adminId, def, "Restored", "Restored previous version to draft: " + def.name(), null);
        }
        page.setUnpublishedChanges(!Objects.equals(page.getDraftContent(), page.getPublishedContent()));
        return response(def, pages.save(page));
    }

    @Override
    public ImageResponse uploadImage(Long adminId, byte[] data) {
        if (data == null || data.length == 0) throw bad("Choose an image to upload.");
        if (data.length > MAX_IMAGE_BYTES) throw bad("The image is larger than 5 MB.");
        String ext = imageType(data);   // decided from the file's own bytes, not from the name the browser sent
        if (ext == null) throw bad("Use a JPG, PNG, WebP or GIF image.");

        String name = UUID.randomUUID() + "." + ext;
        try {
            Path dir = Path.of(uploadDir, "pages").toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), data);
        } catch (IOException e) {
            log.error("Could not save the page image: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save the image. Please try again.");
        }
        return new ImageResponse(IMAGE_URL + name);
    }

    // ------------------------------------------------------------------ publishing

    /** Copies the draft into the published copy (only when they differ) and writes the history line. */
    private void publishPage(Long adminId, Def def, Page page) {
        if (Objects.equals(page.getDraftContent(), page.getPublishedContent()) && page.getPublishedAt() != null) {
            page.setUnpublishedChanges(false);   // the website already shows exactly this
            return;
        }
        List<Map<String, Object>> before = null;   // the version that was live until now; null on the very first publish
        if (page.getPublishedContent() != null) {
            before = new ArrayList<>();
            before.add(copyMap(page.getPublishedContent()));
        }
        page.setPublishedContent(copyMap(page.getDraftContent()));
        page.setPublishedAt(Instant.now());
        page.setUnpublishedChanges(false);
        pages.save(page);
        record(adminId, def, "Published", "Published: " + def.name(), before);
    }

    // ------------------------------------------------------------------ validation

    /** Checks the shape of what the admin panel sent and returns the clean copy that is stored. */
    private static Map<String, Object> validateContent(Def def, Map<String, Object> body) {
        if (body == null || body.isEmpty()) throw bad("The page content is missing.");
        Map<String, Object> clean = def.legal() ? validateLegal(def, body) : validateSections(def, body);
        if (textSize(clean) > MAX_TEXT_CHARS) throw bad("The " + def.name() + " page content is too large.");
        return clean;
    }

    /** about / contact / booking: all sections of the page, each once, each with content. Stored in the page's fixed order. */
    private static Map<String, Object> validateSections(Def def, Map<String, Object> body) {
        if (!(body.get("sections") instanceof List<?> list)) throw bad("The page sections are missing.");
        if (list.size() != def.sections().size())
            throw bad("The " + def.name() + " page must have exactly " + def.sections().size() + " sections.");

        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Object o : list) {
            Map<String, Object> s = asMap(o);
            Object id = s == null ? null : s.get("id");
            if (!(id instanceof String) || !def.sections().contains(id))
                throw bad("Unknown section in the " + def.name() + " page: " + id + ".");
            if (byId.put((String) id, s) != null) throw bad("The section \"" + id + "\" appears more than once.");
        }

        Map<String, String> required = REQUIRED.getOrDefault(def.slug(), Map.of());
        List<Object> out = new ArrayList<>();
        for (String sid : def.sections()) {
            Map<String, Object> s = byId.get(sid);
            Map<String, Object> data = asMap(s.get("data"));
            if (data == null) throw bad(def.name() + " › " + sid + ": the section has no content.");

            String field = required.get(sid);
            if (field != null && !(data.get(field) instanceof String t && !t.isBlank()))
                throw bad(def.name() + " › " + sid + ": \"" + field + "\" is required.");
            if (def.slug().equals("contact") && sid.equals("map") && data.get("embed") instanceof String u
                    && !u.isBlank() && !u.trim().toLowerCase().startsWith("https://"))
                throw bad("Contact Us › map: the map link must start with https://");

            Map<String, Object> section = new LinkedHashMap<>();
            section.put("id", sid);
            section.put("visible", !Boolean.FALSE.equals(s.get("visible")));
            section.put("data", copyMap(data));
            out.add(section);
        }
        Map<String, Object> clean = new LinkedHashMap<>();
        clean.put("sections", out);
        return clean;
    }

    /** privacy / terms: title, intro, "last updated" line and 1 or more policy sections (heading + rich text). */
    private static Map<String, Object> validateLegal(Def def, Map<String, Object> body) {
        String h1 = text(body.get("h1")).trim();
        String intro = text(body.get("p")).trim();
        String updated = text(body.get("updated")).trim();
        if (h1.isEmpty()) throw bad("Page title is required.");
        if (updated.isEmpty()) throw bad("The \"Last updated\" line is required.");
        if (h1.length() > 200 || updated.length() > 200) throw bad("The page title and the \"Last updated\" line must be under 200 characters.");
        if (intro.length() > 2000) throw bad("The introduction must be under 2000 characters.");

        if (!(body.get("sections") instanceof List<?> list) || list.isEmpty()) throw bad("Add at least one policy section.");
        if (list.size() > MAX_LEGAL_SECTIONS) throw bad("A page can have at most " + MAX_LEGAL_SECTIONS + " sections.");

        Set<String> ids = new HashSet<>();
        List<Object> out = new ArrayList<>();
        int n = 0;
        for (Object o : list) {
            n++;
            Map<String, Object> s = asMap(o);
            if (s == null) throw bad("Section " + n + " is not valid.");
            String id = text(s.get("id")).trim();
            String h2 = text(s.get("h2")).trim();
            if (h2.isEmpty()) throw bad("Section " + n + ": the section heading is required.");
            if (h2.length() > 300 || id.length() > 80) throw bad("Section " + n + ": the heading or anchor id is too long.");
            if (!id.isEmpty() && !ids.add(id)) throw bad("Two sections use the same anchor id \"" + id + "\".");

            Map<String, Object> section = new LinkedHashMap<>();
            section.put("id", id);
            section.put("h2", h2);
            section.put("html", cleanHtml(text(s.get("html"))));
            out.add(section);
        }
        Map<String, Object> clean = new LinkedHashMap<>();
        clean.put("h1", h1);
        clean.put("p", intro);
        clean.put("updated", updated);
        clean.put("sections", out);
        return clean;
    }

    /** Removes scripts, iframes, event handlers (onclick=...) and javascript: links from rich text. */
    private static String cleanHtml(String html) {
        String s = HTML_BLOCKS.matcher(html).replaceAll("");
        s = HTML_TAGS.matcher(s).replaceAll("");
        s = HTML_EVENTS.matcher(s).replaceAll("");
        s = HTML_JS_URLS.matcher(s).replaceAll("$1$2#");
        return s;
    }

    // ------------------------------------------------------------------ helpers

    private static Def def(String slug) {
        Def d = slug == null ? null : PAGES.get(slug.trim().toLowerCase());
        if (d == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown page \"" + slug
                    + "\". Pages managed here: about, contact, booking, privacy, terms. The homepage has its own module.");
        return d;
    }

    private OverviewResponse buildOverview() {
        List<PageSummary> list = new ArrayList<>();
        int drafts = 0;
        for (Def def : PAGES.values()) {
            Page p = pages.findBySlug(def.slug()).orElse(null);
            String status = statusOf(p);
            if (status.equals("Draft")) drafts++;
            int count = 0;
            if (p != null && p.getDraftContent() != null && p.getDraftContent().get("sections") instanceof List<?> l) count = l.size();
            list.add(new PageSummary(def.slug(), def.name(), def.url(), def.legal() ? "legal" : "sections", status,
                    p != null && p.getDraftContent() != null && p.isUnpublishedChanges(), count,
                    p == null ? null : p.getDraftUpdatedAt(), p == null ? null : p.getPublishedAt()));
        }
        Page home = pages.findBySlug(HOME_SLUG).orElse(null);
        String homeStatus = home == null ? "Empty" : (home.isUnpublishedChanges() || home.getPublishedAt() == null ? "Draft" : "Published");
        return new OverviewResponse(list, homeStatus, drafts);
    }

    private static String statusOf(Page p) {
        if (p == null || p.getDraftContent() == null) return "Empty";
        return p.isUnpublishedChanges() || p.getPublishedAt() == null ? "Draft" : "Published";
    }

    private static PageResponse response(Def def, Page p) {
        String type = def.legal() ? "legal" : "sections";
        if (p == null || p.getDraftContent() == null)
            return new PageResponse(def.slug(), def.name(), type, "Empty", false, false, null, null, null);
        return new PageResponse(def.slug(), def.name(), type, statusOf(p), p.isUnpublishedChanges(), p.getPublishedAt() != null,
                p.getDraftUpdatedAt(), p.getPublishedAt(), p.getDraftContent());
    }

    /** Adds one line to the content history. A line that carries a snapshot also trims the older snapshots of that page. */
    private void record(Long adminId, Def def, String action, String description, List<Map<String, Object>> snapshot) {
        ContentHistory h = new ContentHistory();
        h.setUnit(def.slug());
        h.setModule(def.name());
        h.setAction(action);
        h.setDescription(description);
        h.setAdminId(adminId);
        h.setCreatedBy(adminId == null ? "Admin" : admins.findById(adminId).map(Admin::getFullName).orElse("Admin"));
        h.setSnapshot(snapshot);
        histories.save(h);

        if (snapshot != null) {
            List<ContentHistory> withCopy = histories.findByUnitAndSnapshotIsNotNullOrderByCreatedAtDescIdDesc(def.slug());
            if (withCopy.size() > KEEP_SNAPSHOTS) {
                List<ContentHistory> old = withCopy.subList(KEEP_SNAPSHOTS, withCopy.size());
                old.forEach(o -> o.setSnapshot(null));
                histories.saveAll(old);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map<?, ?> ? (Map<String, Object>) o : null;
    }

    private static String text(Object o) {
        return o == null ? "" : o.toString();
    }

    /** Total number of characters of all text in the content. */
    private static long textSize(Object v) {
        if (v instanceof String s) return s.length();
        long n = 0;
        if (v instanceof Map<?, ?> m) for (Object x : m.values()) n += textSize(x);
        else if (v instanceof List<?> l) for (Object x : l) n += textSize(x);
        return n;
    }

    /** Deep copy, so the draft and the published copy never share the same objects. */
    private static Object deepCopy(Object v) {
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            m.forEach((k, x) -> out.put(String.valueOf(k), deepCopy(x)));
            return out;
        }
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>(l.size());
            l.forEach(x -> out.add(deepCopy(x)));
            return out;
        }
        return v;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> copyMap(Map<String, Object> m) {
        return m == null ? new LinkedHashMap<>() : (Map<String, Object>) deepCopy(m);
    }

    /** "jpg", "png", "gif" or "webp" when the bytes really are that image type, otherwise null. */
    private static String imageType(byte[] d) {
        if (d.length < 12) return null;
        if ((d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "jpg";
        if ((d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "png";
        if (d[0] == 'G' && d[1] == 'I' && d[2] == 'F' && d[3] == '8') return "gif";
        if (d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') return "webp";
        return null;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}