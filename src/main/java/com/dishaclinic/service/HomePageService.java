package com.dishaclinic.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Homepage Builder. The homepage is a fixed list of 14 sections; each has an id, a visible switch and a free-form
 * "data" object (the fields of that section). The admin works on a draft and publishes it when ready; the website reads only the published copy.
 * The request/response shapes are the small records below, so no extra DTO files are needed.
 */
public interface HomePageService {

    /** One section, used both in requests and responses. */
    record SectionDto(String id, Boolean visible, Map<String, Object> data) {}

    record SaveRequest(List<SectionDto> sections) {}

    /**
     * status: "Empty" (nothing saved yet - the admin panel shows its starting content), "Draft" (has changes that are not live) or "Published".
     * sections are in the order the admin arranged them, hidden ones included.
     */
    record HomePageResponse(String status, boolean unpublishedChanges, boolean everPublished, Instant draftUpdatedAt,
                            Instant publishedAt, int visibleSections, int totalSections, List<SectionDto> sections) {}

    /** What the public website gets: only the published, visible sections, in published order. */
    record PublicHomePage(Instant publishedAt, List<SectionDto> sections) {}

    record HistoryItem(Long id, String action, String description, String createdBy, Instant createdAt, boolean restorable) {}

    record ImageResponse(String url) {}

    /** The draft for the admin panel. */
    HomePageResponse getDraft();

    /** Saves the whole draft (all 14 sections). Nothing goes live until publish(). */
    HomePageResponse saveDraft(Long adminId, SaveRequest request);

    /** Makes the saved draft live. The version that was live before is kept so it can be restored. */
    HomePageResponse publish(Long adminId);

    /** Newest first. */
    List<HistoryItem> history(int limit);

    /** Puts the version that was live before the given "Published" line back into the draft (not live until published again). */
    HomePageResponse restore(Long adminId, Long historyId);

    /** Takes an image as bytes, saves it as a file and returns its URL path (e.g. /uploads/homepage/xxxx.jpg) to store in the image field. */
    ImageResponse uploadImage(Long adminId, byte[] image);

    /** Public: the live homepage. 404 until it has been published once. */
    PublicHomePage getPublished();
}