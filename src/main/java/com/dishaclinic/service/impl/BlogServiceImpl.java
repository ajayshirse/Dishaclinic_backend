package com.dishaclinic.service.impl;

import com.dishaclinic.entity.Admin;
import com.dishaclinic.entity.Blog;
import com.dishaclinic.entity.ContentHistory;
import com.dishaclinic.entity.Page;
import com.dishaclinic.repository.AdminRepository;
import com.dishaclinic.repository.BlogRepository;
import com.dishaclinic.repository.ContentHistoryRepository;
import com.dishaclinic.repository.PageRepository;
import com.dishaclinic.service.BlogService;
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
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class BlogServiceImpl implements BlogService {

    private static final Logger log = LoggerFactory.getLogger(BlogServiceImpl.class);

    // ------------------------------------------------------------------ what an article looks like (same field names as the admin panel)

    /** Text fields of an article, in the order they are stored. A missing one is stored as an empty text. */
    private static final List<String> TEXT_FIELDS = List.of("title", "excerpt", "category", "date", "read", "card_author", "thumb",
            "thumb_alt", "card_btn", "featured_label", "sub", "author", "author_i", "hero_img", "hero_alt", "lead", "intro_html",
            "note_pre", "note_link", "note_service", "note_post", "share_t", "author_name", "author_cred", "cta_t", "cta_p",
            "toc_t", "rel_t", "band_h2", "band_p");

    /** Fields that must not be empty (the same ones the admin panel marks as required). */
    private static final Map<String, String> REQUIRED = Map.of("title", "Blog title", "excerpt", "Short description",
            "category", "Category", "date", "Publish date");

    /** Rich text fields (shown as HTML on the website): scripts and event handlers are removed when saving. */
    private static final Set<String> RICH_FIELDS = Set.of("intro_html");

    /** Lists of texts (button labels, share buttons). */
    private static final List<String> LIST_FIELDS = List.of("share_btns", "cta_btns", "band_btns");

    private static final List<String> DEFAULT_SHARE = List.of("WhatsApp", "Facebook", "LinkedIn");

    /** The six articles that already exist on the website. Their first Save creates them in the database. */
    private static final List<String> ORIGINAL = List.of("hernia-symptoms-types-and-when-surgery-is-needed",
            "laser-piles-treatment-how-it-works-and-recovery", "kidney-stone-symptoms-prevention-and-treatment",
            "gallbladder-stone-symptoms-and-treatment", "piles-vs-fissure-symptoms-causes-when-to-see-doctor",
            "laparoscopic-surgery-recovery-what-to-expect");

    /** Words that are already used by the fixed addresses of this API, so an article cannot be called that. */
    private static final Set<String> RESERVED_SLUGS = Set.of("image", "publish-all", "new", "hidden");

    /** The starting sections of a new article: { anchor id, heading, highlight as alert }. */
    private static final List<Object[]> STARTER = List.of(
            new Object[]{"what-is-it", "What is it?", false}, new Object[]{"common-symptoms", "Common symptoms", false},
            new Object[]{"causes-and-risk-factors", "Causes and risk factors", false},
            new Object[]{"how-it-is-diagnosed", "How it is diagnosed", false}, new Object[]{"treatment-options", "Treatment options", false},
            new Object[]{"recovery-and-aftercare", "Recovery and aftercare", false}, new Object[]{"preventing-it", "Prevention", false},
            new Object[]{"when-to-seek-urgent-help", "When to seek urgent help", true},
            new Object[]{"questions-patients-commonly-ask", "Questions patients commonly ask", false},
            new Object[]{"conclusion", "Conclusion", false});

    /** When a new article is created, these values are copied from the newest article (author, button texts, sidebar and closing CTA ...). */
    private static final List<String> COPY_FROM_NEWEST = List.of("category", "author", "author_i", "card_author", "author_name",
            "author_cred", "card_btn", "note_service", "share_t", "toc_t", "rel_t", "cta_t", "cta_p", "cta_btns", "band_h2",
            "band_p", "band_btns", "note_pre", "note_link", "note_post", "featured_label");

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    // ------------------------------------------------------------------ dates ("18 Nov 2026")

    private static final DateTimeFormatter DATE_SHORT = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_LONG = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DATE_TODAY = DateTimeFormatter.ofPattern("dd MMM uuuu", Locale.ENGLISH);

    // ------------------------------------------------------------------ the Blogs listing page (/blogs/)

    private static final String LISTING_SLUG = "blogs-page";
    private static final String LISTING_NAME = "Blogs page";

    // ------------------------------------------------------------------ limits and images

    private static final int MAX_SECTIONS = 60;
    private static final int MAX_RELATED = 12;
    private static final int MAX_SHORT_TEXT = 5000;      // one ordinary text field
    private static final int MAX_TEXT_CHARS = 800_000;   // all text of one article together

    private static final String IMAGE_URL = "/uploads/blogs/";
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;

    /** How many "Published" lines of one article keep their restorable copy. */
    private static final int KEEP_SNAPSHOTS = 12;

    // Rich text is shown as HTML on the website, so scripts and event handlers are removed when saving.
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
    private BlogRepository blogs;

    @Autowired
    private PageRepository pages;

    @Autowired
    private ContentHistoryRepository histories;

    @Autowired
    private AdminRepository admins;

    // ================================================================== articles: read

    @Override
    @Transactional(readOnly = true)
    public OverviewResponse overview() {
        return buildOverview();
    }

    @Override
    @Transactional(readOnly = true)
    public BlogResponse get(String slug) {
        return response(find(slug));
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoryItem> history(String slug, int limit) {
        return historyOf(unitOf(find(slug).getSlug()), limit);
    }

    // ================================================================== articles: write

    @Override
    @Transactional
    public BlogResponse create(Long adminId, CreateRequest request) {
        String title = request == null || request.title() == null ? "" : request.title().trim();
        if (title.isEmpty()) throw bad("Enter a title.");
        if (title.length() > 300) throw bad("The title must be under 300 characters.");
        String slug = request.slug() == null || request.slug().isBlank() ? slugify(title) : slugify(request.slug());
        // history.unit is VARCHAR(80) and holds "post:" + slug, so a slug can be at most 75 characters
        if (slug.length() > 75) slug = slug.substring(0, 75).replaceAll("-+$", "");
        if (!SLUG.matcher(slug).matches()) throw bad("The URL slug can only have letters, numbers and hyphens (up to 120 characters).");
        if (RESERVED_SLUGS.contains(slug)) throw bad("\"" + slug + "\" cannot be used as a URL slug. Choose another one.");
        if (blogs.existsBySlug(slug)) throw bad("That slug already exists.");

        List<Blog> all = blogs.findAllByOrderByDraftDateDescIdDesc();
        if (all.isEmpty()) throw bad("Save the existing articles first, then add a new one.");

        Blog b = new Blog();
        b.setSlug(slug);
        b.setAddedByAdmin(true);
        applyDraft(b, buildNew(all.get(0).getDraftContent(), title, slug));
        b.setDraftUpdatedAt(Instant.now());
        b = blogs.save(b);
        record(adminId, unitOf(slug), "Blog: " + title, "Draft", "Added blog (draft): " + title, null);
        return response(b);
    }

    @Override
    @Transactional
    public BlogResponse save(Long adminId, String slug, Map<String, Object> body) {
        String key = cleanSlug(slug);
        Blog b = blogs.findBySlug(key).orElse(null);
        if (b == null && !ORIGINAL.contains(key))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown article \"" + key + "\". Add a new article with POST /api/blogs.");
        Map<String, Object> content = validatePost(key, body, knownSlugs(), true);

        if (b == null) {
            b = new Blog();
            b.setSlug(key);
            b.setAddedByAdmin(false);
            applyDraft(b, content);
            b.setDraftUpdatedAt(Instant.now());
            b = blogs.save(b);
            record(adminId, unitOf(key), blogLabel(b), "Draft", "Saved draft: " + blogLabel(b), null);
        } else if (!Objects.equals(b.getDraftContent(), content)) {
            applyDraft(b, content);
            b.setDraftUpdatedAt(Instant.now());
            record(adminId, unitOf(key), blogLabel(b), "Draft", "Saved draft: " + blogLabel(b), null);
        }
        b.setUnpublishedChanges(!Objects.equals(b.getDraftContent(), b.getPublishedContent()));
        return response(blogs.save(b));
    }

    @Override
    @Transactional
    public BlogResponse setVisibility(Long adminId, String slug, boolean visible) {
        Blog b = find(slug);
        if (b.isDraftVisible() != visible) {
            Map<String, Object> content = copyMap(b.getDraftContent());
            content.put("visible", visible);
            applyDraft(b, content);
            b.setDraftUpdatedAt(Instant.now());
            record(adminId, unitOf(b.getSlug()), "Blog Management", "Draft", (visible ? "Showed" : "Hid") + " blog: " + b.getTitle(), null);
        }
        b.setUnpublishedChanges(!Objects.equals(b.getDraftContent(), b.getPublishedContent()));
        return response(blogs.save(b));
    }

    @Override
    @Transactional
    public void delete(Long adminId, String slug) {
        Blog b = find(slug);
        if (!b.isAddedByAdmin()) throw bad("Only articles added from the admin panel can be deleted. Hide this article instead.");
        blogs.delete(b);
        // other drafts must not keep pointing at the deleted article
        for (Blog o : blogs.findAllByOrderByDraftDateDescIdDesc()) {
            if (o.getSlug().equals(b.getSlug())) continue;
            if (o.getDraftContent().get("related") instanceof List<?> rel && rel.contains(b.getSlug())) {
                Map<String, Object> content = copyMap(o.getDraftContent());
                List<Object> kept = new ArrayList<>();
                ((List<?>) content.get("related")).forEach(r -> {
                    if (!b.getSlug().equals(r)) kept.add(r);
                });
                content.put("related", kept);
                applyDraft(o, content);
                o.setDraftUpdatedAt(Instant.now());
                o.setUnpublishedChanges(!Objects.equals(o.getDraftContent(), o.getPublishedContent()));
                blogs.save(o);
            }
        }
        record(adminId, "blogs", "Blog Management", "Draft", "Deleted new blog: " + b.getTitle(), null);
    }

    @Override
    @Transactional
    public BlogResponse publish(Long adminId, String slug) {
        Blog b = find(slug);
        publishBlog(adminId, b);
        return response(b);
    }

    @Override
    @Transactional
    public OverviewResponse publishAll(Long adminId) {
        for (Blog b : blogs.findAllByOrderByDraftDateDescIdDesc()) publishBlog(adminId, b);
        pages.findBySlug(LISTING_SLUG).filter(p -> p.getDraftContent() != null).ifPresent(p -> publishListingPage(adminId, p));
        return buildOverview();
    }

    @Override
    @Transactional
    public BlogResponse restore(Long adminId, String slug, Long historyId) {
        Blog b = find(slug);
        String unit = unitOf(b.getSlug());
        ContentHistory h = histories.findById(historyId).filter(x -> unit.equals(x.getUnit()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That version was not found."));
        if (h.getSnapshot() == null || h.getSnapshot().isEmpty()) throw bad("This version can no longer be restored.");

        Set<String> known = knownSlugs();
        Map<String, Object> content = validatePost(b.getSlug(), withoutMissingRelated(h.getSnapshot().get(0), known), known, true);
        if (!Objects.equals(b.getDraftContent(), content)) {
            applyDraft(b, content);
            b.setDraftUpdatedAt(Instant.now());
            record(adminId, unit, blogLabel(b), "Restored", "Restored previous version to draft: " + blogLabel(b), null);
        }
        b.setUnpublishedChanges(!Objects.equals(b.getDraftContent(), b.getPublishedContent()));
        return response(blogs.save(b));
    }

    // ================================================================== Blogs listing page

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
                .orElseThrow(() -> bad("Nothing to publish yet. Save the Blogs page first."));
        publishListingPage(adminId, page);
        return listingResponse(page);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoryItem> listingHistory(int limit) {
        return historyOf(LISTING_SLUG, limit);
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
            Path dir = Path.of(uploadDir, "blogs").toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Files.write(dir.resolve(name), data);
        } catch (IOException e) {
            log.error("Could not save the blog image: {}", e.getMessage());
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save the image. Please try again.");
        }
        return new ImageResponse(IMAGE_URL + name);
    }

    // ================================================================== public website

    @Override
    @Transactional(readOnly = true)
    public List<PublicCard> publicBlogs(String category) {
        List<PublicCard> out = new ArrayList<>();
        for (Blog b : blogs.findByPublishedAtIsNotNullAndPublishedVisibleTrueOrderByPublishedDateDescIdDesc()) {
            PublicCard c = card(b);
            if (category == null || category.isBlank() || c.category().equalsIgnoreCase(category.trim())) out.add(c);
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> hiddenBlogSlugs() {
        return blogs.findAll().stream()
                .filter(b -> b.getPublishedAt() != null && !Boolean.TRUE.equals(b.getPublishedVisible()))
                .map(Blog::getSlug).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public PublicPost publicPost(String slug) {
        Blog b = blogs.findBySlug(cleanSlug(slug))
                .filter(x -> x.getPublishedAt() != null && x.getPublishedContent() != null && Boolean.TRUE.equals(x.getPublishedVisible()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found."));
        Map<String, Object> content = copyMap(b.getPublishedContent());

        Map<String, Blog> live = new HashMap<>();
        for (Blog o : blogs.findByPublishedAtIsNotNullAndPublishedVisibleTrueOrderByPublishedDateDescIdDesc()) live.put(o.getSlug(), o);
        List<PublicCard> related = new ArrayList<>();
        if (content.get("related") instanceof List<?> rel) {
            for (Object r : rel) {
                Blog o = r instanceof String s ? live.get(s) : null;
                if (o != null && !o.getSlug().equals(b.getSlug())) related.add(card(o));
            }
        }
        return new PublicPost(b.getSlug(), b.getPublishedAt(), content, related);
    }

    @Override
    @Transactional(readOnly = true)
    public PublicListing publicListing() {
        Page page = pages.findBySlug(LISTING_SLUG).filter(p -> p.getPublishedContent() != null && p.getPublishedAt() != null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "The Blogs page has not been published yet."));
        return new PublicListing(page.getPublishedAt(), page.getPublishedContent());
    }

    // ================================================================== publishing

    /** Copies the draft into the published copy (only when they differ) and writes the history line. */
    private void publishBlog(Long adminId, Blog b) {
        if (Objects.equals(b.getDraftContent(), b.getPublishedContent()) && b.getPublishedAt() != null) {
            b.setUnpublishedChanges(false);   // the website already shows exactly this
            return;
        }
        List<Map<String, Object>> before = null;   // the version that was live until now; null on the very first publish
        if (b.getPublishedContent() != null) {
            before = new ArrayList<>();
            before.add(copyMap(b.getPublishedContent()));
        }
        b.setPublishedContent(copyMap(b.getDraftContent()));
        b.setPublishedVisible(b.isDraftVisible());
        b.setPublishedDate(b.getDraftDate());
        b.setPublishedAt(Instant.now());
        b.setUnpublishedChanges(false);
        blogs.save(b);
        record(adminId, unitOf(b.getSlug()), blogLabel(b), "Published", "Published: " + blogLabel(b), before);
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

    /**
     * Checks an article the admin panel sent and returns the clean copy that is stored.
     * strict = false is used only for the empty starting article of "Add blog article" (required fields are not checked yet).
     */
    private static Map<String, Object> validatePost(String slug, Map<String, Object> body, Set<String> known, boolean strict) {
        if (body == null || body.isEmpty()) throw bad("The article content is missing.");
        String bodySlug = text(body.get("slug")).trim();
        if (!bodySlug.isEmpty() && !bodySlug.equals(slug)) throw bad("The article URL (slug) cannot be changed.");

        Map<String, Object> clean = new LinkedHashMap<>();
        clean.put("slug", slug);
        clean.put("visible", !(body.get("visible") instanceof Boolean v) || v);

        for (String f : TEXT_FIELDS) {
            String t = text(body.get(f)).trim();
            if (RICH_FIELDS.contains(f)) {
                t = cleanHtml(text(body.get(f)));
            } else if (t.length() > MAX_SHORT_TEXT) {
                throw bad("Article: \"" + f + "\" is too long.");
            }
            if (strict && REQUIRED.containsKey(f) && t.isEmpty()) throw bad("Article: \"" + REQUIRED.get(f) + "\" is required.");
            if (f.equals("thumb") || f.equals("hero_img")) checkLink("Article: the " + f, t);
            clean.put(f, t);
        }
        if (strict || !text(clean.get("date")).isEmpty()) parseDate(text(clean.get("date")));
        if (text(clean.get("title")).length() > 300) throw bad("Article: the title must be under 300 characters.");
        if (text(clean.get("category")).length() > 100) throw bad("Article: the category must be under 100 characters.");
        clean.put("featured", Boolean.TRUE.equals(body.get("featured")));

        clean.put("sections", validateSections(body.get("sections"), strict));
        for (String f : LIST_FIELDS) {
            List<Object> items = textList(body.get(f), f, 12);
            clean.put(f, body.get(f) == null && f.equals("share_btns") ? new ArrayList<Object>(DEFAULT_SHARE) : items);
        }
        clean.put("related", validateRelated(slug, body.get("related"), known));

        if (textSize(clean) > MAX_TEXT_CHARS) throw bad("The article content is too large.");
        return clean;
    }

    /** The article sections: heading is required; a blank anchor id is created from the heading. */
    private static List<Object> validateSections(Object value, boolean strict) {
        if (!(value instanceof List<?> list) || (strict && list.isEmpty())) throw bad("Add at least one article section.");
        if (list.size() > MAX_SECTIONS) throw bad("An article can have at most " + MAX_SECTIONS + " sections.");

        Set<String> used = new HashSet<>();
        int n = 0;
        for (Object o : list) {   // first the anchor ids the admin typed himself
            n++;
            Map<String, Object> s = asMap(o);
            if (s == null) throw bad("Section " + n + " is not valid.");
            String id = text(s.get("id")).trim();
            if (id.length() > 80) throw bad("Section " + n + ": the anchor id is too long.");
            if (!id.isEmpty() && !used.add(id)) throw bad("Two sections use the same anchor id \"" + id + "\".");
        }
        List<Object> out = new ArrayList<>();
        n = 0;
        for (Object o : list) {
            n++;
            Map<String, Object> s = asMap(o);
            String h2 = text(s.get("h2")).trim();
            if (strict && h2.isEmpty()) throw bad("Section " + n + ": the section heading is required.");
            if (h2.length() > 300) throw bad("Section " + n + ": the heading is too long.");

            String id = text(s.get("id")).trim();
            if (id.isEmpty()) {
                String base = slugify(h2);
                if (base.length() > 70) base = base.substring(0, 70).replaceAll("-+$", "");
                if (base.isEmpty()) base = "section-" + n;
                id = base;
                for (int k = 2; used.contains(id); k++) id = base + "-" + k;
                used.add(id);
            }
            Map<String, Object> section = new LinkedHashMap<>();
            section.put("id", id);
            section.put("h2", h2);
            section.put("alert", Boolean.TRUE.equals(s.get("alert")));
            section.put("html", cleanHtml(text(s.get("html"))));
            out.add(section);
        }
        return out;
    }

    /** Related articles: a list of article slugs (not the article itself, no duplicates, only articles that exist). */
    private static List<Object> validateRelated(String self, Object value, Set<String> known) {
        List<Object> out = new ArrayList<>();
        if (value == null) return out;
        if (!(value instanceof List<?> list)) throw bad("Related posts must be a list.");
        if (list.size() > MAX_RELATED) throw bad("Choose at most " + MAX_RELATED + " related posts.");
        Set<String> seen = new HashSet<>();
        for (Object o : list) {
            String s = text(o).trim();
            if (s.isEmpty() || !SLUG.matcher(s).matches()) throw bad("A related post is not valid: " + s + ".");
            if (s.equals(self)) throw bad("An article cannot be related to itself.");
            if (!known.contains(s)) throw bad("The related post \"" + s + "\" does not exist.");
            if (seen.add(s)) out.add(s);
        }
        return out;
    }

    /** The Blogs listing page: heading, introduction and highlight pills. */
    private static Map<String, Object> validateListing(Map<String, Object> body) {
        if (body == null || body.isEmpty()) throw bad("The page content is missing.");
        String h1 = text(body.get("h1")).trim();
        String p = text(body.get("p")).trim();
        if (h1.isEmpty()) throw bad("Blogs page › Page heading: \"h1\" is required.");
        if (h1.length() > 300 || p.length() > 2000) throw bad("Blogs page: the heading or introduction is too long.");
        Map<String, Object> clean = new LinkedHashMap<>();
        clean.put("h1", h1);
        clean.put("p", p);
        clean.put("pills", textList(body.get("pills"), "pills", 12));
        return clean;
    }

    private static LocalDate parseDate(String s) {
        String t = s == null ? "" : s.trim().replaceAll("\\s+", " ");
        for (DateTimeFormatter f : List.of(DATE_SHORT, DATE_LONG)) {
            try {
                return LocalDate.parse(t, f);
            } catch (DateTimeParseException ignored) {
                // tries the next format
            }
        }
        throw bad("Article: the publish date must look like 18 Nov 2026.");
    }

    /** A list of texts without blank lines. */
    private static List<Object> textList(Object v, String name, int max) {
        List<Object> out = new ArrayList<>();
        if (v == null) return out;
        if (!(v instanceof List<?> list)) throw bad("\"" + name + "\" must be a list.");
        for (Object o : list) {
            String t = text(o).trim();
            if (t.length() > 300) throw bad("\"" + name + "\": an item is too long.");
            if (!t.isEmpty()) out.add(t);
        }
        if (out.size() > max) throw bad("\"" + name + "\" can have at most " + max + " items.");
        return out;
    }

    /** Removes scripts, iframes, event handlers (onclick=...) and javascript: links from rich text. */
    private static String cleanHtml(String html) {
        String s = HTML_BLOCKS.matcher(html).replaceAll("");
        s = HTML_TAGS.matcher(s).replaceAll("");
        s = HTML_EVENTS.matcher(s).replaceAll("");
        s = HTML_JS_URLS.matcher(s).replaceAll("$1$2#");
        return s;
    }

    /** Blocks javascript: / data: links (image links) - everything else (paths, https, {{tokens}}) is allowed. */
    private static void checkLink(String where, String v) {
        String t = v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("javascript:") || t.startsWith("vbscript:") || t.startsWith("data:text") || t.startsWith("data:application"))
            throw bad(where + " link is not allowed.");
    }

    // ================================================================== new article

    /** The starting content of a new article: its own title, slug and today's date; author, button texts, sidebar and closing CTA copied from the newest article. */
    private static Map<String, Object> buildNew(Map<String, Object> newest, String title, String slug) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("slug", slug);
        t.put("visible", false);
        t.put("title", title);
        t.put("featured", false);
        t.put("date", LocalDate.now().format(DATE_TODAY));
        t.put("read", "5 min read");
        for (String k : COPY_FROM_NEWEST) {
            if (newest.get(k) != null) t.put(k, deepCopy(newest.get(k)));
        }
        List<Object> sections = new ArrayList<>();
        for (Object[] s : STARTER) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s[0]);
            m.put("h2", s[1]);
            m.put("alert", s[2]);
            m.put("html", "");
            sections.add(m);
        }
        t.put("sections", sections);
        t.put("related", new ArrayList<>());
        t.put("share_btns", new ArrayList<Object>(DEFAULT_SHARE));
        return validatePost(slug, t, Set.of(), false);
    }

    // ================================================================== helpers

    private Blog find(String slug) {
        return blogs.findBySlug(cleanSlug(slug)).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Article \"" + slug + "\" was not found. If it is one of the original articles, save it once first."));
    }

    /** Slugs of every article that can be linked as related: the saved ones and the six original ones. */
    private Set<String> knownSlugs() {
        Set<String> s = new HashSet<>(ORIGINAL);
        blogs.findAllByOrderByDraftDateDescIdDesc().forEach(b -> s.add(b.getSlug()));
        return s;
    }

    /** An old version may point at an article that was deleted since; those links are dropped instead of blocking the restore. */
    private static Map<String, Object> withoutMissingRelated(Map<String, Object> content, Set<String> known) {
        Map<String, Object> copy = copyMap(content);
        if (copy.get("related") instanceof List<?> rel) {
            List<Object> kept = new ArrayList<>();
            rel.forEach(r -> {
                if (r instanceof String s && known.contains(s)) kept.add(s);
            });
            copy.put("related", kept);
        }
        return copy;
    }

    private static String cleanSlug(String slug) {
        return slug == null ? "" : slug.trim().toLowerCase(Locale.ROOT);
    }

    private static String slugify(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        String slug = n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+)|(-+$)", "");
        return slug.length() > 100 ? slug.substring(0, 100).replaceAll("-+$", "") : slug;
    }

    private static String unitOf(String slug) {
        return "post:" + cleanSlug(slug);
    }

    private static String blogLabel(Blog b) {
        return "Blog: " + b.getTitle();
    }

    /** Copies the clean content into the entity, together with the columns the lists use. */
    private static void applyDraft(Blog b, Map<String, Object> content) {
        b.setDraftContent(content);
        b.setTitle(text(content.get("title")));
        b.setCategory(text(content.get("category")));
        b.setDraftVisible(!Boolean.FALSE.equals(content.get("visible")));
        String date = text(content.get("date"));
        b.setDraftDate(date.isEmpty() ? LocalDate.now() : parseDate(date));
    }

    private OverviewResponse buildOverview() {
        List<Blog> all = blogs.findAllByOrderByDraftDateDescIdDesc();
        List<PostSummary> list = new ArrayList<>();
        Set<String> categories = new LinkedHashSet<>();
        int drafts = 0;
        int live = 0;
        for (Blog b : all) {
            Map<String, Object> c = b.getDraftContent();
            String status = statusOf(b);
            if (status.equals("Draft")) drafts++;
            if (b.isDraftVisible()) live++;
            if (!b.getCategory().isBlank()) categories.add(b.getCategory());
            int sections = c.get("sections") instanceof List<?> l ? l.size() : 0;
            list.add(new PostSummary(b.getSlug(), b.getTitle(), text(c.get("excerpt")), b.getCategory(), text(c.get("date")),
                    text(c.get("read")), Boolean.TRUE.equals(c.get("featured")), b.isDraftVisible(), b.isAddedByAdmin(), status,
                    b.isUnpublishedChanges(), text(c.get("thumb")), text(c.get("thumb_alt")), sections, b.getDraftUpdatedAt(), b.getPublishedAt()));
        }
        Page lp = pages.findBySlug(LISTING_SLUG).orElse(null);
        String lStatus = listingStatus(lp);
        if (lStatus.equals("Draft")) drafts++;
        ListingSummary ls = new ListingSummary(lStatus, lp != null && lp.getDraftContent() != null && lp.isUnpublishedChanges(),
                lp == null ? null : lp.getDraftUpdatedAt(), lp == null ? null : lp.getPublishedAt());
        return new OverviewResponse(all.isEmpty(), all.size(), live, all.size() - live, list, new ArrayList<>(categories), ls, drafts);
    }

    private static PublicCard card(Blog b) {
        Map<String, Object> c = b.getPublishedContent() == null ? Map.of() : b.getPublishedContent();
        return new PublicCard(b.getSlug(), text(c.get("title")), text(c.get("excerpt")), text(c.get("category")), text(c.get("date")),
                text(c.get("read")), Boolean.TRUE.equals(c.get("featured")), text(c.get("thumb")), text(c.get("thumb_alt")),
                text(c.get("card_author")), text(c.get("card_btn")), text(c.get("featured_label")));
    }

    private static String statusOf(Blog b) {
        return b.isUnpublishedChanges() || b.getPublishedAt() == null ? "Draft" : "Published";
    }

    private static String listingStatus(Page p) {
        if (p == null || p.getDraftContent() == null) return "Empty";
        return p.isUnpublishedChanges() || p.getPublishedAt() == null ? "Draft" : "Published";
    }

    private static BlogResponse response(Blog b) {
        return new BlogResponse(b.getSlug(), b.getTitle(), b.isDraftVisible(), b.isAddedByAdmin(), statusOf(b), b.isUnpublishedChanges(),
                b.getPublishedAt() != null, b.getDraftUpdatedAt(), b.getPublishedAt(), b.getDraftContent());
    }

    private static ListingResponse listingResponse(Page p) {
        if (p == null || p.getDraftContent() == null) return new ListingResponse("Empty", false, false, null, null, null);
        return new ListingResponse(listingStatus(p), p.isUnpublishedChanges(), p.getPublishedAt() != null, p.getDraftUpdatedAt(),
                p.getPublishedAt(), p.getDraftContent());
    }

    private List<HistoryItem> historyOf(String unit, int limit) {
        return histories.findByUnitOrderByCreatedAtDescIdDesc(unit, PageRequest.of(0, Math.max(1, Math.min(limit, 100)))).stream()
                .map(h -> new HistoryItem(h.getId(), h.getAction(), h.getDescription(), h.getCreatedBy(), h.getCreatedAt(),
                        h.getSnapshot() != null && !h.getSnapshot().isEmpty()))
                .toList();
    }

    /** Adds one line to the content history. A line that carries a snapshot also trims the older snapshots of that unit. */
    private void record(Long adminId, String unit, String module, String action, String description, List<Map<String, Object>> snapshot) {
        ContentHistory h = new ContentHistory();
        h.setUnit(unit);
        h.setModule(fit(module, 80));
        h.setAction(action);
        h.setDescription(fit(description, 255));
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

    /** Cuts a text to the column size, so a long blog title can never make the save fail. */
    private static String fit(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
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