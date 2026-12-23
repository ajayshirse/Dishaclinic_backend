package com.dishaclinic.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Blogs module: the blog articles (/blogs/{slug}/) and the Blogs listing page (/blogs/).
 *
 * An article is one JSON document with the fields of the admin panel (title, excerpt, category, date, read, featured, visible, thumb,
 * hero_img, lead, intro_html, sections [ { id, h2, alert, html } ], related [slugs], share_btns, cta_btns, band_btns ...).
 * The Blogs listing page is:  { "h1": "...", "p": "...", "pills": [ "...", "..." ] }
 *
 * The admin works on drafts and publishes each article (and the listing page) when ready; the website reads only the published copies.
 * The request/response shapes are the small records below, so no extra DTO files are needed.
 */
public interface BlogService {

    // ----------------------------------------------------------- requests

    record CreateRequest(String title, String slug) {}

    record VisibilityRequest(Boolean visible) {}

    // ----------------------------------------------------------- responses (admin)

    /** One row of the blog list. status: "Draft" or "Published". deletable is true only for articles added from the admin panel. */
    record PostSummary(String slug, String title, String excerpt, String category, String date, String read, boolean featured,
                       boolean visible, boolean deletable, String status, boolean unpublishedChanges, String thumb, String thumbAlt,
                       int sectionCount, Instant draftUpdatedAt, Instant publishedAt) {}

    /** status: "Empty" (nothing saved yet - the admin panel then shows its starting content), "Draft" or "Published". */
    record ListingSummary(String status, boolean unpublishedChanges, Instant draftUpdatedAt, Instant publishedAt) {}

    /**
     * empty is true while no article has been saved yet (the admin panel then saves its starting articles first).
     * live = visible articles, hidden = the others, categories = every category in use (for the filter and the category field).
     */
    record OverviewResponse(boolean empty, int total, int live, int hidden, List<PostSummary> posts, List<String> categories,
                            ListingSummary listingPage, int draftCount) {}

    record BlogResponse(String slug, String title, boolean visible, boolean deletable, String status, boolean unpublishedChanges,
                        boolean everPublished, Instant draftUpdatedAt, Instant publishedAt, Map<String, Object> content) {}

    /** content is null while status is "Empty". */
    record ListingResponse(String status, boolean unpublishedChanges, boolean everPublished, Instant draftUpdatedAt,
                           Instant publishedAt, Map<String, Object> content) {}

    record HistoryItem(Long id, String action, String description, String createdBy, Instant createdAt, boolean restorable) {}

    record ImageResponse(String url) {}

    // ----------------------------------------------------------- responses (public website)

    /** One article card for the Blogs page and the related-posts block (published, visible articles only). */
    record PublicCard(String slug, String title, String excerpt, String category, String date, String read, boolean featured,
                      String thumb, String thumbAlt, String cardAuthor, String cardBtn, String featuredLabel) {}

    /** One live article. related holds the cards of its related articles that are live too. */
    record PublicPost(String slug, Instant publishedAt, Map<String, Object> content, List<PublicCard> related) {}

    record PublicListing(Instant publishedAt, Map<String, Object> content) {}

    // ----------------------------------------------------------- articles

    OverviewResponse overview();

    BlogResponse get(String slug);

    /** Adds a new, hidden article with the usual article sections ready to fill (same as "Add blog article" in the admin panel). */
    BlogResponse create(Long adminId, CreateRequest request);

    /** Save Changes of one article. The first save of one of the original articles creates it. */
    BlogResponse save(Long adminId, String slug, Map<String, Object> content);

    /** The "Show on website" switch of the blog list. It changes the draft; it goes live with the next publish. */
    BlogResponse setVisibility(Long adminId, String slug, boolean visible);

    /** Deletes an article that was added from the admin panel. The original articles can only be hidden. */
    void delete(Long adminId, String slug);

    BlogResponse publish(Long adminId, String slug);

    /** Publishes every article and the listing page that has unpublished changes. */
    OverviewResponse publishAll(Long adminId);

    List<HistoryItem> history(String slug, int limit);

    /** Puts the version that was live before the given "Published" line back into the draft (not live until published again). */
    BlogResponse restore(Long adminId, String slug, Long historyId);

    // ----------------------------------------------------------- Blogs listing page (/blogs/)

    ListingResponse getListing();

    ListingResponse saveListing(Long adminId, Map<String, Object> content);

    ListingResponse publishListing(Long adminId);

    List<HistoryItem> listingHistory(int limit);

    ListingResponse restoreListing(Long adminId, Long historyId);

    // ----------------------------------------------------------- images and public website

    /** Saves an image (thumbnail, hero image) as a file and returns its URL path to store in the image field. */
    ImageResponse uploadImage(Long adminId, byte[] image);

    /** Published and visible articles, newest first. category is optional (case does not matter). */
    List<PublicCard> publicBlogs(String category);

    /** One live article. 404 if it is not published or is hidden. */
    PublicPost publicPost(String slug);

    /** Public: articles that were published as hidden, so the website can take their cards away. */
    List<String> hiddenBlogSlugs();

    /** The live Blogs listing page. 404 until published once. */
    PublicListing publicListing();
}