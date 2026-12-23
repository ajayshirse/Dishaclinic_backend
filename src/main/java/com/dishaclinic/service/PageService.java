package com.dishaclinic.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Page Management: the five static pages of the website - about, contact, booking, privacy and terms.
 * (The homepage has its own module, HomePageService.)
 *
 * about / contact / booking content:  { "sections": [ { "id": "...", "visible": true, "data": { ... } }, ... ] }   (fixed set of sections)
 * privacy / terms content:            { "h1": "...", "p": "...", "updated": "...", "sections": [ { "id": "...", "h2": "...", "html": "..." }, ... ] }
 *
 * The admin works on a draft and publishes each page when ready; the website reads only the published copy.
 * The request/response shapes are the small records below, so no extra DTO files are needed.
 */
public interface PageService {

    /** One row of the Page Management overview. status: "Empty" (nothing saved yet), "Draft" or "Published". */
    record PageSummary(String slug, String name, String url, String type, String status, boolean unpublishedChanges,
                       int sectionCount, Instant draftUpdatedAt, Instant publishedAt) {}

    /** homepageStatus is the status of the Homepage Builder page (shown read-only in the overview). */
    record OverviewResponse(List<PageSummary> pages, String homepageStatus, int draftPages) {}

    /** content is null while status is "Empty" (nothing saved yet - the admin panel then shows its starting content). */
    record PageResponse(String slug, String name, String type, String status, boolean unpublishedChanges, boolean everPublished,
                        Instant draftUpdatedAt, Instant publishedAt, Map<String, Object> content) {}

    /** What the public website gets: only the published copy (hidden sections left out). */
    record PublicPage(String slug, Instant publishedAt, Map<String, Object> content) {}

    record HistoryItem(Long id, String action, String description, String createdBy, Instant createdAt, boolean restorable) {}

    record ImageResponse(String url) {}

    /** All five pages with their status. */
    OverviewResponse overview();

    /** The draft of one page for the admin panel. */
    PageResponse getDraft(String slug);

    /** Saves the whole page as the draft. Nothing goes live until publish(). */
    PageResponse saveDraft(Long adminId, String slug, Map<String, Object> content);

    /** Makes the saved draft of one page live. The version that was live before is kept so it can be restored. */
    PageResponse publish(Long adminId, String slug);

    /** Publishes every page that has unpublished changes ("Publish all" in the overview). */
    OverviewResponse publishAll(Long adminId);

    /** History of one page, newest first. */
    List<HistoryItem> history(String slug, int limit);

    /** Puts the version that was live before the given "Published" line back into the draft (not live until published again). */
    PageResponse restore(Long adminId, String slug, Long historyId);

    /** Saves an image (doctor photo, certificate, gallery ...) as a file and returns its URL path to store in the image field. */
    ImageResponse uploadImage(Long adminId, byte[] image);

    /** Public: the live page. 404 until it has been published once. */
    PublicPage getPublished(String slug);
}