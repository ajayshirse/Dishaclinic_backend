package com.dishaclinic.service.impl;

import com.dishaclinic.entity.Admin;
import com.dishaclinic.entity.ContentHistory;
import com.dishaclinic.entity.Page;
import com.dishaclinic.entity.PageSection;
import com.dishaclinic.repository.AdminRepository;
import com.dishaclinic.repository.ContentHistoryRepository;
import com.dishaclinic.repository.PageRepository;
import com.dishaclinic.repository.PageSectionRepository;
import com.dishaclinic.service.HomePageService;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class HomePageServiceImpl implements HomePageService {

    private static final Logger log = LoggerFactory.getLogger(HomePageServiceImpl.class);

    /** The page row and the history "unit" for the homepage. */
    private static final String SLUG = "home";
    private static final String NAME = "Homepage";

    /** The 14 sections of the homepage (same ids as the admin panel). Their order here is only the default; the admin can rearrange them. */
    private static final List<String> SECTIONS = List.of("hero", "stats", "about", "surgeon", "spec", "laser", "atclinic",
            "pguide", "journey", "herbal", "reviews", "visit", "faq", "cta");

    private static final String IMAGE_URL = "/uploads/homepage/";
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;

    /** How many "Published" lines keep their restorable copy. */
    private static final int KEEP_SNAPSHOTS = 12;

    /** Folder for uploaded files. Same setting as the profile photo (UPLOAD_DIR / app.upload-dir). */
    @Value("${app.upload-dir:uploads}")
    private String uploadDir;

    @Autowired
    private PageRepository pages;

    @Autowired
    private PageSectionRepository sections;

    @Autowired
    private ContentHistoryRepository histories;

    @Autowired
    private AdminRepository admins;

    // ------------------------------------------------------------------ read

    @Override
    @Transactional(readOnly = true)
    public HomePageResponse getDraft() {
        Page page = pages.findBySlug(SLUG).orElse(null);
        if (page == null) return new HomePageResponse("Empty", false, false, null, null, 0, 0, List.of());
        return draftResponse(page, sections.findByPageIdOrderByDraftPositionAsc(page.getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public PublicHomePage getPublished() {
        Page page = pages.findBySlug(SLUG).filter(p -> p.getPublishedAt() != null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "The homepage has not been published yet."));
        List<SectionDto> live = sections.findByPageIdAndPublishedPositionIsNotNullOrderByPublishedPositionAsc(page.getId()).stream()
                .filter(s -> !Boolean.FALSE.equals(s.getPublishedVisible()))
                .map(s -> new SectionDto(s.getSectionKey(), true, s.getPublishedData()))
                .toList();
        return new PublicHomePage(page.getPublishedAt(), live);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoryItem> history(int limit) {
        return histories.findByUnitOrderByCreatedAtDescIdDesc(SLUG, PageRequest.of(0, Math.max(1, Math.min(limit, 100)))).stream()
                .map(h -> new HistoryItem(h.getId(), h.getAction(), h.getDescription(), h.getCreatedBy(), h.getCreatedAt(),
                        h.getSnapshot() != null && !h.getSnapshot().isEmpty()))
                .toList();
    }

    // ------------------------------------------------------------------ write

    @Override
    @Transactional
    public HomePageResponse saveDraft(Long adminId, SaveRequest request) {
        List<SectionDto> incoming = validate(request == null ? null : request.sections());
        Page page = pages.findBySlug(SLUG).orElseGet(() -> {
            Page p = new Page();
            p.setSlug(SLUG);
            p.setName(NAME);
            return pages.save(p);
        });
        if (applyDraft(page, incoming)) {
            page.setDraftUpdatedAt(Instant.now());
            record(adminId, "Draft", "Saved draft: " + NAME, null);
        }
        return finish(page);
    }

    @Override
    @Transactional
    public HomePageResponse publish(Long adminId) {
        Page page = pages.findBySlug(SLUG).orElseThrow(() -> bad("Nothing to publish yet. Save the homepage first."));
        List<PageSection> rows = sections.findByPageIdOrderByDraftPositionAsc(page.getId());
        if (rows.isEmpty()) throw bad("Nothing to publish yet. Save the homepage first.");
        if (!differs(rows)) return draftResponse(page, rows);   // the website already shows exactly this

        List<Map<String, Object>> before = publishedSnapshot(rows);   // null on the very first publish
        for (PageSection r : rows) {
            r.setPublishedPosition(r.getDraftPosition());
            r.setPublishedVisible(r.isDraftVisible());
            r.setPublishedData(copyMap(r.getDraftData()));
        }
        sections.saveAll(rows);
        page.setUnpublishedChanges(false);
        page.setPublishedAt(Instant.now());
        pages.save(page);
        record(adminId, "Published", "Published: " + NAME, before);
        return draftResponse(page, rows);
    }

    @Override
    @Transactional
    @SuppressWarnings("unchecked")
    public HomePageResponse restore(Long adminId, Long historyId) {
        ContentHistory h = histories.findById(historyId).filter(x -> SLUG.equals(x.getUnit()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That version was not found."));
        if (h.getSnapshot() == null || h.getSnapshot().isEmpty()) throw bad("This version can no longer be restored.");

        List<SectionDto> incoming = new ArrayList<>();
        for (Map<String, Object> m : h.getSnapshot()) {
            Object id = m.get("id");
            Object data = m.get("data");
            incoming.add(new SectionDto(id == null ? null : id.toString(),
                    !Boolean.FALSE.equals(m.get("visible")),
                    data instanceof Map<?, ?> ? (Map<String, Object>) data : null));
        }
        validate(incoming);

        Page page = pages.findBySlug(SLUG).orElseThrow(() -> bad("Nothing to restore yet."));
        if (applyDraft(page, incoming)) {
            page.setDraftUpdatedAt(Instant.now());
            record(adminId, "Restored", "Restored previous version to draft: " + NAME, null);
        }
        return finish(page);
    }

    @Override
    public ImageResponse uploadImage(Long adminId, byte[] data) {
        if (data == null || data.length == 0) throw bad("Choose an image to upload.");
        if (data.length > MAX_IMAGE_BYTES) throw bad("The image is larger than 5 MB.");
        String ext = imageType(data);   // decided from the file's own bytes, not from the name the browser sent
        if (ext == null) throw bad("Use a JPG, PNG, WebP or GIF image.");

        String name = UUID.randomUUID() + "." + ext;
        try {
            Path dir = Path.of(uploadDir, "homepage").toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), data);
        } catch (IOException e) {
            log.error("Could not save the homepage image: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save the image. Please try again.");
        }
        return new ImageResponse(IMAGE_URL + name);
    }

    // ------------------------------------------------------------------ helpers

    /** Checks the shape of what the admin panel sent: all 14 known sections, each once, each with content, and exactly 2 herbal products. */
    private List<SectionDto> validate(List<SectionDto> list) {
        if (list == null || list.isEmpty()) throw bad("The homepage sections are missing.");
        if (list.size() != SECTIONS.size()) throw bad("The homepage must have all " + SECTIONS.size() + " sections.");
        Set<String> seen = new HashSet<>();
        for (SectionDto s : list) {
            if (s == null || s.id() == null || !SECTIONS.contains(s.id()))
                throw bad("Unknown homepage section: " + (s == null ? "null" : s.id()) + ".");
            if (!seen.add(s.id())) throw bad("The section \"" + s.id() + "\" appears more than once.");
            if (s.data() == null) throw bad("The section \"" + s.id() + "\" has no content.");
            if (s.id().equals("herbal") && !(s.data().get("products") instanceof List<?> p && p.size() == 2))
                throw bad("Herbal Products must have exactly 2 products.");
        }
        return list;
    }

    /** Writes the incoming sections into the draft rows (creating them the first time). Returns true when anything really changed. */
    private boolean applyDraft(Page page, List<SectionDto> incoming) {
        Map<String, PageSection> byKey = new HashMap<>();
        for (PageSection r : sections.findByPageIdOrderByDraftPositionAsc(page.getId())) byKey.put(r.getSectionKey(), r);

        boolean changed = false;
        List<PageSection> all = new ArrayList<>();
        for (int i = 0; i < incoming.size(); i++) {
            SectionDto d = incoming.get(i);
            boolean visible = !Boolean.FALSE.equals(d.visible());
            Map<String, Object> data = copyMap(d.data());

            PageSection row = byKey.get(d.id());
            if (row == null) {
                row = new PageSection();
                row.setPageId(page.getId());
                row.setSectionKey(d.id());
                changed = true;
            } else if (!Objects.equals(row.getDraftPosition(), i) || row.isDraftVisible() != visible || !Objects.equals(row.getDraftData(), data)) {
                changed = true;
            }
            row.setDraftPosition(i);
            row.setDraftVisible(visible);
            row.setDraftData(data);
            all.add(row);
        }
        sections.saveAll(all);
        page.setUnpublishedChanges(differs(all));
        return changed;
    }

    /** True when the draft is not the same as the published copy (or nothing has been published yet). */
    private static boolean differs(List<PageSection> rows) {
        for (PageSection s : rows) {
            if (s.getPublishedPosition() == null) return true;
            if (!Objects.equals(s.getDraftPosition(), s.getPublishedPosition())) return true;
            if (!Boolean.valueOf(s.isDraftVisible()).equals(s.getPublishedVisible())) return true;
            if (!Objects.equals(s.getDraftData(), s.getPublishedData())) return true;
        }
        return false;
    }

    /** The currently published sections as a list (id, visible, data) in published order, or null when nothing is published yet. */
    private static List<Map<String, Object>> publishedSnapshot(List<PageSection> rows) {
        List<PageSection> live = rows.stream().filter(r -> r.getPublishedPosition() != null)
                .sorted(Comparator.comparing(PageSection::getPublishedPosition)).toList();
        if (live.isEmpty()) return null;
        List<Map<String, Object>> out = new ArrayList<>();
        for (PageSection r : live) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getSectionKey());
            m.put("visible", !Boolean.FALSE.equals(r.getPublishedVisible()));
            m.put("data", copyMap(r.getPublishedData()));
            out.add(m);
        }
        return out;
    }

    private HomePageResponse finish(Page page) {
        pages.save(page);
        return draftResponse(page, sections.findByPageIdOrderByDraftPositionAsc(page.getId()));
    }

    private static HomePageResponse draftResponse(Page page, List<PageSection> rows) {
        List<SectionDto> list = rows.stream().map(r -> new SectionDto(r.getSectionKey(), r.isDraftVisible(), r.getDraftData())).toList();
        boolean everPublished = page.getPublishedAt() != null;
        String status = page.isUnpublishedChanges() || !everPublished ? "Draft" : "Published";
        int visible = (int) rows.stream().filter(PageSection::isDraftVisible).count();
        return new HomePageResponse(status, page.isUnpublishedChanges(), everPublished, page.getDraftUpdatedAt(), page.getPublishedAt(),
                visible, rows.size(), list);
    }

    /** Adds one line to the content history. A line that carries a snapshot also trims the older snapshots. */
    private void record(Long adminId, String action, String description, List<Map<String, Object>> snapshot) {
        ContentHistory h = new ContentHistory();
        h.setUnit(SLUG);
        h.setModule(NAME);
        h.setAction(action);
        h.setDescription(description);
        h.setAdminId(adminId);
        h.setCreatedBy(adminId == null ? "Admin" : admins.findById(adminId).map(Admin::getFullName).orElse("Admin"));
        h.setSnapshot(snapshot);
        histories.save(h);

        if (snapshot != null) {
            List<ContentHistory> withCopy = histories.findByUnitAndSnapshotIsNotNullOrderByCreatedAtDescIdDesc(SLUG);
            if (withCopy.size() > KEEP_SNAPSHOTS) {
                List<ContentHistory> old = withCopy.subList(KEEP_SNAPSHOTS, withCopy.size());
                old.forEach(o -> o.setSnapshot(null));
                histories.saveAll(old);
            }
        }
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