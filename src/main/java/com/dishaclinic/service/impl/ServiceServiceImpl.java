package com.dishaclinic.service.impl;

import com.dishaclinic.entity.Admin;
import com.dishaclinic.entity.ClinicService;
import com.dishaclinic.entity.ContentHistory;
import com.dishaclinic.entity.Page;
import com.dishaclinic.repository.AdminRepository;
import com.dishaclinic.repository.ContentHistoryRepository;
import com.dishaclinic.repository.PageRepository;
import com.dishaclinic.repository.ServiceRepository;
import com.dishaclinic.service.ServiceService;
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
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ServiceServiceImpl implements ServiceService {

    private static final Logger log = LoggerFactory.getLogger(ServiceServiceImpl.class);

    // ------------------------------------------------------------------ what a service looks like (same ids and labels as the admin panel)

    /** The 20 sections of every service page, in page order. The layout is fixed; only the content is edited. */
    private static final List<String> SECTIONS = List.of("hero", "stats", "overview", "types", "symptoms", "causes", "diagnosis",
            "nonsurgical", "surgery", "laser", "journey", "recovery", "ignored", "myths", "cost", "why", "visit", "faq", "cta", "medical");

    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("hero", "Hero"), Map.entry("stats", "At a Glance (stats)"), Map.entry("overview", "Overview"),
            Map.entry("types", "Types & Approaches"), Map.entry("symptoms", "Symptoms & When to See a Specialist"),
            Map.entry("causes", "Causes & Risk Factors"), Map.entry("diagnosis", "Diagnosis"), Map.entry("nonsurgical", "Non-Surgical Care"),
            Map.entry("surgery", "Surgery Information"), Map.entry("laser", "Laser Option / Procedure Information"),
            Map.entry("journey", "Treatment Journey"), Map.entry("recovery", "Recovery & Aftercare"), Map.entry("ignored", "Complications"),
            Map.entry("myths", "Myths & Facts"), Map.entry("cost", "Cost & Planning"), Map.entry("why", "Why Choose DISHA"),
            Map.entry("visit", "Clinic Location"), Map.entry("faq", "FAQs"), Map.entry("cta", "Final CTA"), Map.entry("medical", "Medical disclaimer"));

    /** The field every section must have filled (the same ones the admin panel marks as required): section -> field. */
    private static final Map<String, String> REQUIRED = Map.ofEntries(
            Map.entry("hero", "h1"), Map.entry("overview", "h2"), Map.entry("types", "h2"), Map.entry("symptoms", "h2"),
            Map.entry("causes", "h2"), Map.entry("diagnosis", "h2"), Map.entry("nonsurgical", "h2"), Map.entry("surgery", "h2"),
            Map.entry("laser", "h2"), Map.entry("journey", "h2"), Map.entry("recovery", "h2"), Map.entry("ignored", "h2"),
            Map.entry("myths", "h2"), Map.entry("cost", "h2"), Map.entry("why", "h2"), Map.entry("visit", "h2"),
            Map.entry("faq", "h2"), Map.entry("cta", "h2"));

    /** Lists whose every item needs a field filled: { section, list, field }. */
    private static final List<String[]> REQUIRED_ITEMS = List.of(
            new String[]{"stats", "items", "label"}, new String[]{"overview", "minis", "t"}, new String[]{"types", "items", "t"},
            new String[]{"diagnosis", "items", "t"}, new String[]{"journey", "items", "t"}, new String[]{"ignored", "items", "t"},
            new String[]{"why", "points", "t"}, new String[]{"faq", "items", "q"});

    /** The seven services that already exist on the website. Their first Save creates them in the database. */
    private static final List<String> ORIGINAL = List.of("piles-treatment-specialist-kharadi-pune", "fissure-treatment-specialist-kharadi-pune", "fistula-treatment-specialist-kharadi-pune",
            "pilonidal-sinus-treatment-specialist-kharadi-pune", "hernia-surgery-specialist-kharadi-pune", "appendix-surgery-specialist-kharadi-pune", "gallbladder-stone-surgery-specialist-kharadi-pune");

    /** Words that are already used by the fixed addresses of this API, so a service cannot be called that. */
    private static final Set<String> RESERVED_SLUGS = Set.of("order", "image", "publish-all", "new", "hidden");

    /** When a new service is created from an existing one, these text values are kept (labels shared by all services). */
    private static final Set<String> KEEP_TEXT = Set.of("short_label", "hint", "box_btn", "call_btn", "float1", "float2", "note_t", "call_t", "help_t");

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    // ------------------------------------------------------------------ the Services listing page (/services/)

    private static final String LISTING_SLUG = "services-page";
    private static final String LISTING_NAME = "Services page";
    private static final List<String> LISTING_SECTIONS = List.of("header", "section", "help", "others");
    private static final Map<String, String> LISTING_LABELS = Map.of("header", "Page Heading", "section", "Surgical Treatment (cards heading)",
            "help", "\"Not sure what you need?\" card", "others", "Other Conditions + Consultation CTA");
    private static final Map<String, String> LISTING_REQUIRED = Map.of("header", "h1", "section", "h2", "others", "h2");

    // ------------------------------------------------------------------ limits and images

    private static final int MAX_NAME = 200;
    private static final int MAX_TEXT_CHARS = 600_000;   // all text of one service together

    private static final String IMAGE_URL = "/uploads/services/";
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;

    /** How many "Published" lines of one service keep their restorable copy. */
    private static final int KEEP_SNAPSHOTS = 12;

    /** Folder for uploaded files. Same setting as the profile photo (UPLOAD_DIR / app.upload-dir). */
    @Value("${app.upload-dir:uploads}")
    private String uploadDir;

    @Autowired
    private ServiceRepository services;

    @Autowired
    private PageRepository pages;

    @Autowired
    private ContentHistoryRepository histories;

    @Autowired
    private AdminRepository admins;

    // ================================================================== services: read

    @Override
    @Transactional(readOnly = true)
    public OverviewResponse overview() {
        return buildOverview();
    }

    @Override
    @Transactional(readOnly = true)
    public ServiceResponse get(String slug) {
        return response(find(slug));
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoryItem> history(String slug, int limit) {
        return historyOf(find(slug).getSlug(), unitOf(slug), limit);
    }

    // ================================================================== services: write

    @Override
    @Transactional
    public ServiceResponse create(Long adminId, CreateRequest request) {
        String name = request == null || request.name() == null ? "" : request.name().trim();
        if (name.isEmpty()) throw bad("Enter a service name.");
        if (name.length() > MAX_NAME) throw bad("The service name must be under " + MAX_NAME + " characters.");
        String slug = request.slug() == null || request.slug().isBlank() ? slugify(name) : slugify(request.slug());
        if (!SLUG.matcher(slug).matches() || slug.length() > 80) throw bad("The URL slug can only have letters, numbers and hyphens (up to 80 characters).");
        if (RESERVED_SLUGS.contains(slug)) throw bad("\"" + slug + "\" cannot be used as a URL slug. Choose another one.");
        if (services.existsBySlug(slug)) throw bad("That slug already exists.");

        List<ClinicService> all = services.findAllByOrderByDraftOrderAscIdAsc();
        if (all.isEmpty()) throw bad("Save the existing services first, then add a new one.");
        int order = all.stream().mapToInt(ClinicService::getDraftOrder).max().orElse(0) + 1;

        ClinicService s = new ClinicService();
        s.setSlug(slug);
        s.setAddedByAdmin(true);
        applyDraft(s, buildNew(all.get(0).getDraftContent(), name, slug, order));
        s.setDraftUpdatedAt(Instant.now());
        s = services.save(s);
        record(adminId, unitOf(slug), "Service: " + name, "Draft", "Added service (draft): " + name, null);
        return response(s);
    }

    @Override
    @Transactional
    public ServiceResponse save(Long adminId, String slug, Map<String, Object> body) {
        String key = cleanSlug(slug);
        Map<String, Object> content = validateService(key, body);

        ClinicService s = services.findBySlug(key).orElse(null);
        if (s == null) {
            if (!ORIGINAL.contains(key))
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown service \"" + key + "\". Add a new service with POST /api/services.");
            s = new ClinicService();
            s.setSlug(key);
            s.setAddedByAdmin(false);
            applyDraft(s, content);
            s.setDraftUpdatedAt(Instant.now());
            s = services.save(s);
            record(adminId, unitOf(key), serviceLabel(s), "Draft", "Saved draft: " + serviceLabel(s), null);
        } else if (!Objects.equals(s.getDraftContent(), content)) {
            applyDraft(s, content);
            s.setDraftUpdatedAt(Instant.now());
            record(adminId, unitOf(key), serviceLabel(s), "Draft", "Saved draft: " + serviceLabel(s), null);
        }
        s.setUnpublishedChanges(!Objects.equals(s.getDraftContent(), s.getPublishedContent()));
        return response(services.save(s));
    }

    @Override
    @Transactional
    public ServiceResponse setVisibility(Long adminId, String slug, boolean visible) {
        ClinicService s = find(slug);
        if (s.isDraftVisible() != visible) {
            Map<String, Object> content = copyMap(s.getDraftContent());
            content.put("visible", visible);
            applyDraft(s, content);
            s.setDraftUpdatedAt(Instant.now());
            record(adminId, unitOf(s.getSlug()), "Services", "Draft", (visible ? "Showed" : "Hid") + " service: " + s.getName(), null);
        }
        s.setUnpublishedChanges(!Objects.equals(s.getDraftContent(), s.getPublishedContent()));
        return response(services.save(s));
    }

    @Override
    @Transactional
    public OverviewResponse reorder(Long adminId, List<String> slugs) {
        List<ClinicService> all = services.findAllByOrderByDraftOrderAscIdAsc();
        if (all.isEmpty()) throw bad("There are no services to arrange yet.");
        if (slugs == null || slugs.size() != all.size()) throw bad("Send all " + all.size() + " services in the new order.");
        Map<String, ClinicService> bySlug = new LinkedHashMap<>();
        all.forEach(s -> bySlug.put(s.getSlug(), s));
        Set<String> seen = new HashSet<>();
        for (String sl : slugs) {
            if (sl == null || !bySlug.containsKey(sl)) throw bad("Unknown service: " + sl + ".");
            if (!seen.add(sl)) throw bad("The service \"" + sl + "\" appears more than once.");
        }

        boolean changed = false;
        for (int i = 0; i < slugs.size(); i++) {
            ClinicService s = bySlug.get(slugs.get(i));
            int order = i + 1;
            if (s.getDraftOrder() != order) {
                Map<String, Object> content = copyMap(s.getDraftContent());
                content.put("order", order);
                applyDraft(s, content);
                s.setDraftUpdatedAt(Instant.now());
                s.setUnpublishedChanges(!Objects.equals(s.getDraftContent(), s.getPublishedContent()));
                services.save(s);
                changed = true;
            }
        }
        if (changed) record(adminId, "services", "Services", "Draft", "Reordered services", null);
        return buildOverview();
    }

    @Override
    @Transactional
    public void delete(Long adminId, String slug) {
        ClinicService s = find(slug);
        if (!s.isAddedByAdmin()) throw bad("Only services added from the admin panel can be deleted.");
        services.delete(s);
        record(adminId, "services", "Services", "Draft", "Deleted new service: " + s.getName(), null);
    }

    @Override
    @Transactional
    public ServiceResponse publish(Long adminId, String slug) {
        ClinicService s = find(slug);
        publishService(adminId, s);
        return response(s);
    }

    @Override
    @Transactional
    public OverviewResponse publishAll(Long adminId) {
        for (ClinicService s : services.findAllByOrderByDraftOrderAscIdAsc()) publishService(adminId, s);
        pages.findBySlug(LISTING_SLUG).filter(p -> p.getDraftContent() != null).ifPresent(p -> publishListingPage(adminId, p));
        return buildOverview();
    }

    @Override
    @Transactional
    public ServiceResponse restore(Long adminId, String slug, Long historyId) {
        ClinicService s = find(slug);
        String unit = unitOf(s.getSlug());
        ContentHistory h = histories.findById(historyId).filter(x -> unit.equals(x.getUnit()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That version was not found."));
        if (h.getSnapshot() == null || h.getSnapshot().isEmpty()) throw bad("This version can no longer be restored.");

        Map<String, Object> content = validateService(s.getSlug(), h.getSnapshot().get(0));
        if (!Objects.equals(s.getDraftContent(), content)) {
            applyDraft(s, content);
            s.setDraftUpdatedAt(Instant.now());
            record(adminId, unit, serviceLabel(s), "Restored", "Restored previous version to draft: " + serviceLabel(s), null);
        }
        s.setUnpublishedChanges(!Objects.equals(s.getDraftContent(), s.getPublishedContent()));
        return response(services.save(s));
    }

    // ================================================================== Services listing page

    @Override
    @Transactional(readOnly = true)
    public ListingResponse getListing() {
        return listingResponse(pages.findBySlug(LISTING_SLUG).orElse(null));
    }

    @Override
    @Transactional
    public ListingResponse saveListing(Long adminId, Map<String, Object> body) {
        Map<String, Object> content = validateListing(body);
        Page page = pages.findBySlug(LISTING_SLUG).orElseGet(() -> {
            Page p = new Page();
            p.setSlug(LISTING_SLUG);
            p.setName(LISTING_NAME);
            return p;
        });
        if (!Objects.equals(page.getDraftContent(), content)) {
            page.setDraftContent(content);
            page.setDraftUpdatedAt(Instant.now());
            page = pages.save(page);
            record(adminId, LISTING_SLUG, LISTING_NAME, "Draft", "Saved draft: " + LISTING_NAME, null);
        }
        page.setUnpublishedChanges(!Objects.equals(page.getDraftContent(), page.getPublishedContent()));
        return listingResponse(pages.save(page));
    }

    @Override
    @Transactional
    public ListingResponse publishListing(Long adminId) {
        Page page = pages.findBySlug(LISTING_SLUG).filter(p -> p.getDraftContent() != null)
                .orElseThrow(() -> bad("Nothing to publish yet. Save the Services page first."));
        publishListingPage(adminId, page);
        return listingResponse(page);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoryItem> listingHistory(int limit) {
        return historyOf(LISTING_SLUG, LISTING_SLUG, limit);
    }

    @Override
    @Transactional
    public ListingResponse restoreListing(Long adminId, Long historyId) {
        ContentHistory h = histories.findById(historyId).filter(x -> LISTING_SLUG.equals(x.getUnit()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That version was not found."));
        if (h.getSnapshot() == null || h.getSnapshot().isEmpty()) throw bad("This version can no longer be restored.");

        Map<String, Object> content = validateListing(h.getSnapshot().get(0));
        Page page = pages.findBySlug(LISTING_SLUG).orElseThrow(() -> bad("Nothing to restore yet."));
        if (!Objects.equals(page.getDraftContent(), content)) {
            page.setDraftContent(content);
            page.setDraftUpdatedAt(Instant.now());
            record(adminId, LISTING_SLUG, LISTING_NAME, "Restored", "Restored previous version to draft: " + LISTING_NAME, null);
        }
        page.setUnpublishedChanges(!Objects.equals(page.getDraftContent(), page.getPublishedContent()));
        return listingResponse(pages.save(page));
    }

    // ================================================================== images

    @Override
    public ImageResponse uploadImage(Long adminId, byte[] data) {
        if (data == null || data.length == 0) throw bad("Choose an image to upload.");
        if (data.length > MAX_IMAGE_BYTES) throw bad("The image is larger than 5 MB.");
        String ext = imageType(data);   // decided from the file's own bytes, not from the name the browser sent
        if (ext == null) throw bad("Use a JPG, PNG, WebP or GIF image.");

        String name = UUID.randomUUID() + "." + ext;
        try {
            Path dir = Path.of(uploadDir, "services").toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), data);
        } catch (IOException e) {
            log.error("Could not save the service image: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save the image. Please try again.");
        }
        return new ImageResponse(IMAGE_URL + name);
    }

    // ================================================================== public website

    @Override
    @Transactional(readOnly = true)
    public List<PublicCard> publicServices() {
        List<PublicCard> out = new ArrayList<>();
        for (ClinicService s : services.findByPublishedAtIsNotNullAndPublishedVisibleTrueOrderByPublishedOrderAscIdAsc()) {
            Map<String, Object> content = s.getPublishedContent();
            Map<String, Object> listing = asMap(content == null ? null : content.get("listing"));
            out.add(new PublicCard(s.getSlug(), text(content == null ? null : content.get("name")),
                    s.getPublishedOrder() == null ? 0 : s.getPublishedOrder(), listing == null ? new LinkedHashMap<>() : listing));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> hiddenServiceSlugs() {
        return services.findAll().stream()
                .filter(s -> s.getPublishedAt() != null && !Boolean.TRUE.equals(s.getPublishedVisible()))
                .map(ClinicService::getSlug).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PublicService publicService(String slug) {
        ClinicService s = services.findBySlug(slug == null ? "" : slug.trim().toLowerCase())
                .filter(x -> x.getPublishedAt() != null && x.getPublishedContent() != null && Boolean.TRUE.equals(x.getPublishedVisible()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Service not found."));
        Map<String, Object> content = copyMap(s.getPublishedContent());
        // hidden sections never reach the website
        List<Object> live = new ArrayList<>();
        if (content.get("sections") instanceof List<?> all) {
            for (Object sec : all) {
                if (sec instanceof Map<?, ?> m && !Boolean.FALSE.equals(m.get("visible"))) live.add(sec);
            }
        }
        content.put("sections", live);
        return new PublicService(s.getSlug(), s.getPublishedAt(), content);
    }

    @Override
    @Transactional(readOnly = true)
    public PublicListing publicListing() {
        Page page = pages.findBySlug(LISTING_SLUG).filter(p -> p.getPublishedContent() != null && p.getPublishedAt() != null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "The Services page has not been published yet."));
        return new PublicListing(page.getPublishedAt(), page.getPublishedContent());
    }

    // ================================================================== publishing

    /** Copies the draft into the published copy (only when they differ) and writes the history line. */
    private void publishService(Long adminId, ClinicService s) {
        if (Objects.equals(s.getDraftContent(), s.getPublishedContent()) && s.getPublishedAt() != null) {
            s.setUnpublishedChanges(false);   // the website already shows exactly this
            return;
        }
        List<Map<String, Object>> before = null;   // the version that was live until now; null on the very first publish
        if (s.getPublishedContent() != null) {
            before = new ArrayList<>();
            before.add(copyMap(s.getPublishedContent()));
        }
        s.setPublishedContent(copyMap(s.getDraftContent()));
        s.setPublishedVisible(s.isDraftVisible());
        s.setPublishedOrder(s.getDraftOrder());
        s.setPublishedAt(Instant.now());
        s.setUnpublishedChanges(false);
        services.save(s);
        record(adminId, unitOf(s.getSlug()), serviceLabel(s), "Published", "Published: " + serviceLabel(s), before);
    }

    private void publishListingPage(Long adminId, Page page) {
        if (Objects.equals(page.getDraftContent(), page.getPublishedContent()) && page.getPublishedAt() != null) {
            page.setUnpublishedChanges(false);
            return;
        }
        List<Map<String, Object>> before = null;
        if (page.getPublishedContent() != null) {
            before = new ArrayList<>();
            before.add(copyMap(page.getPublishedContent()));
        }
        page.setPublishedContent(copyMap(page.getDraftContent()));
        page.setPublishedAt(Instant.now());
        page.setUnpublishedChanges(false);
        pages.save(page);
        record(adminId, LISTING_SLUG, LISTING_NAME, "Published", "Published: " + LISTING_NAME, before);
    }

    // ================================================================== validation

    /** Checks a service the admin panel sent and returns the clean copy that is stored. */
    private static Map<String, Object> validateService(String slug, Map<String, Object> body) {
        if (body == null || body.isEmpty()) throw bad("The service content is missing.");

        String name = text(body.get("name")).trim();
        if (name.isEmpty()) throw bad("Service: the page name is required.");
        if (name.length() > MAX_NAME) throw bad("Service: the page name must be under " + MAX_NAME + " characters.");
        String bodySlug = text(body.get("slug")).trim();
        if (!bodySlug.isEmpty() && !bodySlug.equals(slug)) throw bad("The service URL (slug) cannot be changed.");
        boolean visible = !(body.get("visible") instanceof Boolean b) || b;
        int order = parseOrder(body.get("order"));

        Map<String, Object> listing = asMap(body.get("listing"));
        if (listing == null) throw bad("Service card: the card details are missing.");
        for (String f : List.of("title", "d")) {
            if (!(listing.get(f) instanceof String t && !t.isBlank())) throw bad("Service card: \"" + f + "\" is required.");
        }
        checkLink("Service card", listing.get("img"));

        if (!(body.get("sections") instanceof List<?> list)) throw bad("The service sections are missing.");
        if (list.size() != SECTIONS.size()) throw bad("A service page must have exactly " + SECTIONS.size() + " sections.");
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Object o : list) {
            Map<String, Object> s = asMap(o);
            Object id = s == null ? null : s.get("id");
            if (!(id instanceof String) || !SECTIONS.contains(id)) throw bad("Unknown section: " + id + ".");
            if (byId.put((String) id, s) != null) throw bad("The section \"" + id + "\" appears more than once.");
        }

        List<Object> out = new ArrayList<>();
        for (String sid : SECTIONS) {
            Map<String, Object> s = byId.get(sid);
            Map<String, Object> data = asMap(s.get("data"));
            String label = "Service › " + LABELS.get(sid);
            if (data == null) throw bad(label + ": the section has no content.");

            String field = REQUIRED.get(sid);
            if (field != null && !(data.get(field) instanceof String t && !t.isBlank())) throw bad(label + ": \"" + field + "\" is required.");
            for (String[] rule : REQUIRED_ITEMS) {
                if (!rule[0].equals(sid) || !(data.get(rule[1]) instanceof List<?> items)) continue;
                int n = 0;
                for (Object it : items) {
                    n++;
                    Map<String, Object> m = asMap(it);
                    if (m == null || !(m.get(rule[2]) instanceof String t && !t.isBlank()))
                        throw bad(label + ": item " + n + " needs \"" + rule[2] + "\".");
                }
            }
            checkImages(label, data);

            Map<String, Object> section = new LinkedHashMap<>();
            section.put("id", sid);
            section.put("visible", !Boolean.FALSE.equals(s.get("visible")));
            section.put("data", copyMap(data));
            out.add(section);
        }

        Map<String, Object> clean = new LinkedHashMap<>();
        clean.put("slug", slug);
        clean.put("name", name);
        clean.put("visible", visible);
        clean.put("order", order);
        clean.put("listing", copyMap(listing));
        clean.put("sections", out);
        if (textSize(clean) > MAX_TEXT_CHARS) throw bad("The service content is too large.");
        return clean;
    }

    /** The Services listing page: its four blocks (heading, cards heading, help card, other conditions). */
    private static Map<String, Object> validateListing(Map<String, Object> body) {
        if (body == null || body.isEmpty()) throw bad("The page content is missing.");
        Map<String, Object> clean = new LinkedHashMap<>();
        for (String id : LISTING_SECTIONS) {
            String label = LISTING_NAME + " › " + LISTING_LABELS.get(id);
            Map<String, Object> data = asMap(body.get(id));
            if (data == null) throw bad(label + ": the section is missing.");
            String field = LISTING_REQUIRED.get(id);
            if (field != null && !(data.get(field) instanceof String t && !t.isBlank())) throw bad(label + ": \"" + field + "\" is required.");
            if (id.equals("others") && asMap(data.get("btn")) != null) checkLink(label, asMap(data.get("btn")).get("u"));
            if (id.equals("help") && data.get("btns") instanceof List<?> btns) {
                for (Object b : btns) {
                    if (asMap(b) != null) checkLink(label, asMap(b).get("u"));
                }
            }
            clean.put(id, copyMap(data));
        }
        if (textSize(clean) > MAX_TEXT_CHARS) throw bad("The page content is too large.");
        return clean;
    }

    private static int parseOrder(Object v) {
        try {
            int n = v instanceof Number num ? num.intValue() : Integer.parseInt(text(v).trim());
            if (n >= 0 && n <= 9999) return n;
        } catch (NumberFormatException ignored) {
            // falls through to the error below
        }
        throw bad("Service: the display order must be a whole number.");
    }

    /** Blocks javascript: / data: links (image and button links) - everything else (paths, https, tel:, mailto:, {{tokens}}) is allowed. */
    private static void checkLink(String where, Object v) {
        if (!(v instanceof String s)) return;
        String t = s.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("javascript:") || t.startsWith("vbscript:") || t.startsWith("data:text") || t.startsWith("data:application"))
            throw bad(where + ": this link is not allowed.");
    }

    private static void checkImages(String where, Object v) {
        if (v instanceof Map<?, ?> m) {
            m.forEach((k, x) -> {
                if ("img".equals(k)) checkLink(where, x);
                checkImages(where, x);
            });
        } else if (v instanceof List<?> l) {
            l.forEach(x -> checkImages(where, x));
        }
    }

    // ================================================================== new service

    /**
     * The starting content of a new service: the structure of an existing service with every text emptied
     * (same as "Add service" in the admin panel), hidden, with its own name, slug and order.
     */
    private static Map<String, Object> buildNew(Map<String, Object> template, String name, String slug, int order) {
        Map<String, Object> t = asMap(blank(copyMap(template)));
        List<?> srcSections = template.get("sections") instanceof List<?> l ? l : List.of();
        List<?> newSections = t.get("sections") instanceof List<?> l ? l : List.of();
        for (int i = 0; i < newSections.size() && i < srcSections.size(); i++) {
            Map<String, Object> o = asMap(asMap(srcSections.get(i)) == null ? null : asMap(srcSections.get(i)).get("data"));
            Map<String, Object> d = asMap(asMap(newSections.get(i)) == null ? null : asMap(newSections.get(i)).get("data"));
            if (o == null || d == null) continue;
            for (String k : KEEP_TEXT) {
                if (o.get(k) instanceof String && d.containsKey(k)) d.put(k, o.get(k));
            }
            // the "At a Glance" tiles keep their labels and suffixes
            if (d.get("items") instanceof List<?> items && o.get("items") instanceof List<?> srcItems
                    && "stats".equals(asMap(newSections.get(i)).get("id"))) {
                for (int n = 0; n < items.size() && n < srcItems.size(); n++) {
                    Map<String, Object> it = asMap(items.get(n));
                    Map<String, Object> x = asMap(srcItems.get(n));
                    if (it != null && x != null) {
                        it.put("label", x.get("label"));
                        it.put("suf", x.get("suf"));
                    }
                }
            }
        }
        Map<String, Object> listing = asMap(t.get("listing"));
        Map<String, Object> srcListing = asMap(template.get("listing"));
        if (listing == null) {
            listing = new LinkedHashMap<>();
            t.put("listing", listing);
        }
        listing.put("title", name);
        listing.put("more", srcListing != null && srcListing.get("more") instanceof String m ? m : "");

        t.put("slug", slug);
        t.put("name", name);
        t.put("visible", false);
        t.put("order", order);
        return t;
    }

    /** Same structure, every text emptied (only "id" and "ico" values are kept). */
    private static Object blank(Object v) {
        if (v instanceof String) return "";
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>(l.size());
            l.forEach(x -> out.add(blank(x)));
            return out;
        }
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            m.forEach((k, x) -> out.put(String.valueOf(k),
                    (("id".equals(k) || "ico".equals(k)) && x instanceof String) ? x : blank(x)));
            return out;
        }
        return v;
    }

    // ================================================================== helpers

    private ClinicService find(String slug) {
        return services.findBySlug(cleanSlug(slug)).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Service \"" + slug + "\" was not found. If it is one of the original services, save it once first."));
    }

    private static String cleanSlug(String slug) {
        return slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT);
    }

    private static String slugify(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+)|(-+$)", "");
    }

    private static String unitOf(String slug) {
        return "svc:" + cleanSlug(slug);
    }

    private static String serviceLabel(ClinicService s) {
        return "Service: " + s.getName();
    }

    /** Copies the clean content into the entity, together with the columns the lists use. */
    private static void applyDraft(ClinicService s, Map<String, Object> content) {
        s.setDraftContent(content);
        s.setName(text(content.get("name")));
        s.setDraftVisible(!Boolean.FALSE.equals(content.get("visible")));
        s.setDraftOrder(content.get("order") instanceof Number n ? n.intValue() : 0);
    }

    private OverviewResponse buildOverview() {
        List<ClinicService> all = services.findAllByOrderByDraftOrderAscIdAsc();
        List<ServiceSummary> list = new ArrayList<>();
        int drafts = 0;
        for (ClinicService s : all) {
            String status = statusOf(s);
            if (status.equals("Draft")) drafts++;
            int count = 0;
            int hidden = 0;
            if (s.getDraftContent().get("sections") instanceof List<?> secs) {
                count = secs.size();
                for (Object sec : secs) {
                    if (sec instanceof Map<?, ?> m && Boolean.FALSE.equals(m.get("visible"))) hidden++;
                }
            }
            Map<String, Object> listing = asMap(s.getDraftContent().get("listing"));
            list.add(new ServiceSummary(s.getSlug(), s.getName(), s.isDraftVisible(), s.getDraftOrder(), s.isAddedByAdmin(), status,
                    s.isUnpublishedChanges(), count, hidden, listing == null ? new LinkedHashMap<>() : listing,
                    s.getDraftUpdatedAt(), s.getPublishedAt()));
        }
        Page lp = pages.findBySlug(LISTING_SLUG).orElse(null);
        String lStatus = listingStatus(lp);
        if (lStatus.equals("Draft")) drafts++;
        ListingSummary ls = new ListingSummary(lStatus, lp != null && lp.getDraftContent() != null && lp.isUnpublishedChanges(),
                lp == null ? null : lp.getDraftUpdatedAt(), lp == null ? null : lp.getPublishedAt());
        return new OverviewResponse(all.isEmpty(), list, ls, drafts);
    }

    private static String statusOf(ClinicService s) {
        return s.isUnpublishedChanges() || s.getPublishedAt() == null ? "Draft" : "Published";
    }

    private static String listingStatus(Page p) {
        if (p == null || p.getDraftContent() == null) return "Empty";
        return p.isUnpublishedChanges() || p.getPublishedAt() == null ? "Draft" : "Published";
    }

    private static ServiceResponse response(ClinicService s) {
        return new ServiceResponse(s.getSlug(), s.getName(), s.isDraftVisible(), s.getDraftOrder(), s.isAddedByAdmin(), statusOf(s),
                s.isUnpublishedChanges(), s.getPublishedAt() != null, s.getDraftUpdatedAt(), s.getPublishedAt(), s.getDraftContent());
    }

    private static ListingResponse listingResponse(Page p) {
        if (p == null || p.getDraftContent() == null) return new ListingResponse("Empty", false, false, null, null, null);
        return new ListingResponse(listingStatus(p), p.isUnpublishedChanges(), p.getPublishedAt() != null, p.getDraftUpdatedAt(),
                p.getPublishedAt(), p.getDraftContent());
    }

    private List<HistoryItem> historyOf(String slug, String unit, int limit) {
        return histories.findByUnitOrderByCreatedAtDescIdDesc(unit, PageRequest.of(0, Math.max(1, Math.min(limit, 100)))).stream()
                .map(h -> new HistoryItem(h.getId(), h.getAction(), h.getDescription(), h.getCreatedBy(), h.getCreatedAt(),
                        h.getSnapshot() != null && !h.getSnapshot().isEmpty()))
                .toList();
    }

    /** Adds one line to the content history. A line that carries a snapshot also trims the older snapshots of that unit. */
    private void record(Long adminId, String unit, String module, String action, String description, List<Map<String, Object>> snapshot) {
        ContentHistory h = new ContentHistory();
        h.setUnit(unit);
        h.setModule(module.length() > 80 ? module.substring(0, 80) : module);
        h.setAction(action);
        h.setDescription(description.length() > 255 ? description.substring(0, 255) : description);
        h.setAdminId(adminId);
        h.setCreatedBy(adminId == null ? "Admin" : admins.findById(adminId).map(Admin::getFullName).orElse("Admin"));
        h.setSnapshot(snapshot);
        histories.save(h);

        if (snapshot != null) {
            List<ContentHistory> withCopy = histories.findByUnitAndSnapshotIsNotNullOrderByCreatedAtDescIdDesc(unit);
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