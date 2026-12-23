package com.dishaclinic.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Services module: the service pages (/services/{slug}/) and the Services listing page (/services/).
 *
 * A service is one JSON document:
 *   { "slug", "name", "visible", "order", "listing": { title, d, img, alt, num, badge, more },
 *     "sections": [ { "id", "visible", "data": { ... } } x 20 ] }
 * The Services listing page is:  { "header": {...}, "section": {...}, "help": {...}, "others": {...} }
 *
 * The admin works on drafts and publishes each service (and the listing page) when ready; the website reads only the published copies.
 * The request/response shapes are the small records below, so no extra DTO files are needed.
 */
public interface ServiceService {

    // ----------------------------------------------------------- requests

    record CreateRequest(String name, String slug) {}

    record VisibilityRequest(Boolean visible) {}

    /** All service slugs in the new order. */
    record OrderRequest(List<String> slugs) {}

    // ----------------------------------------------------------- responses (admin)

    /** One card of the services overview. status: "Draft" or "Published". deletable is true only for services added from the admin panel. */
    record ServiceSummary(String slug, String name, boolean visible, int order, boolean deletable, String status,
                          boolean unpublishedChanges, int sectionCount, int hiddenSections, Map<String, Object> listing,
                          Instant draftUpdatedAt, Instant publishedAt) {}

    /** status: "Empty" (nothing saved yet - the admin panel then shows its starting content), "Draft" or "Published". */
    record ListingSummary(String status, boolean unpublishedChanges, Instant draftUpdatedAt, Instant publishedAt) {}

    /** empty is true while no service has been saved yet (the admin panel then saves its starting services first). */
    record OverviewResponse(boolean empty, List<ServiceSummary> services, ListingSummary listingPage, int draftCount) {}

    record ServiceResponse(String slug, String name, boolean visible, int order, boolean deletable, String status,
                           boolean unpublishedChanges, boolean everPublished, Instant draftUpdatedAt, Instant publishedAt,
                           Map<String, Object> content) {}

    /** content is null while status is "Empty". */
    record ListingResponse(String status, boolean unpublishedChanges, boolean everPublished, Instant draftUpdatedAt,
                           Instant publishedAt, Map<String, Object> content) {}

    record HistoryItem(Long id, String action, String description, String createdBy, Instant createdAt, boolean restorable) {}

    record ImageResponse(String url) {}

    // ----------------------------------------------------------- responses (public website)

    /** One service card for the homepage / Services page / menus (published, visible services only). */
    record PublicCard(String slug, String name, int order, Map<String, Object> listing) {}

    /** One live service page (hidden sections left out). */
    record PublicService(String slug, Instant publishedAt, Map<String, Object> content) {}

    record PublicListing(Instant publishedAt, Map<String, Object> content) {}

    // ----------------------------------------------------------- services

    OverviewResponse overview();

    ServiceResponse get(String slug);

    /** Adds a new, hidden service with all 20 sections ready to fill (same as "Add service" in the admin panel). */
    ServiceResponse create(Long adminId, CreateRequest request);

    /** Save Changes of one service. The first save of one of the original services creates it. */
    ServiceResponse save(Long adminId, String slug, Map<String, Object> content);

    /** The "Show on website" switch of the services list. It changes the draft; it goes live with the next publish. */
    ServiceResponse setVisibility(Long adminId, String slug, boolean visible);

    /** The arrows of the services list: stores the new order for all services (draft). */
    OverviewResponse reorder(Long adminId, List<String> slugs);

    /** Deletes a service that was added from the admin panel. The original services cannot be deleted. */
    void delete(Long adminId, String slug);

    ServiceResponse publish(Long adminId, String slug);

    /** Publishes every service and the listing page that has unpublished changes. */
    OverviewResponse publishAll(Long adminId);

    List<HistoryItem> history(String slug, int limit);

    /** Puts the version that was live before the given "Published" line back into the draft (not live until published again). */
    ServiceResponse restore(Long adminId, String slug, Long historyId);

    // ----------------------------------------------------------- Services listing page (/services/)

    ListingResponse getListing();

    ListingResponse saveListing(Long adminId, Map<String, Object> content);

    ListingResponse publishListing(Long adminId);

    List<HistoryItem> listingHistory(int limit);

    ListingResponse restoreListing(Long adminId, Long historyId);

    // ----------------------------------------------------------- images and public website

    /** Saves an image (card, section photos) as a file and returns its URL path to store in the image field. */
    ImageResponse uploadImage(Long adminId, byte[] image);

    /** Published and visible services, in published order. */
    List<PublicCard> publicServices();

    /** One live service. 404 if it is not published or is hidden. */
    PublicService publicService(String slug);

    /** Public: services that were published as hidden, so the website can take their cards and menu links away. */
    List<String> hiddenServiceSlugs();

    /** The live Services listing page. 404 until published once. */
    PublicListing publicListing();
}