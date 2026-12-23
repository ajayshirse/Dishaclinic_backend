package com.dishaclinic.controller;

import com.dishaclinic.service.ServiceService;
import com.dishaclinic.service.ServiceService.CreateRequest;
import com.dishaclinic.service.ServiceService.HistoryItem;
import com.dishaclinic.service.ServiceService.ImageResponse;
import com.dishaclinic.service.ServiceService.ListingResponse;
import com.dishaclinic.service.ServiceService.OrderRequest;
import com.dishaclinic.service.ServiceService.OverviewResponse;
import com.dishaclinic.service.ServiceService.PublicCard;
import com.dishaclinic.service.ServiceService.PublicListing;
import com.dishaclinic.service.ServiceService.PublicService;
import com.dishaclinic.service.ServiceService.ServiceResponse;
import com.dishaclinic.service.ServiceService.VisibilityRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Services module. The admin calls /api/services/** and /api/services-page/** (signed in; the admin id comes from the login cookie,
 * never from the request). The public website calls GET /api/public/services, /api/public/services/{slug} and
 * /api/public/services-page, which need no login and only ever return the published copies.
 */
@RestController
@RequestMapping("/api")
public class ServiceController {

    @Autowired
    private ServiceService serviceService;

    // ------------------------------------------------------------ the services list

    /** Overview: every service with its status, plus the status of the Services listing page. */
    @GetMapping("/services")
    public OverviewResponse overview() {
        return serviceService.overview();
    }

    /** "Add service": creates a new hidden service with all 20 sections ready to fill. Body: { "name": "...", "slug": "optional" } */
    @PostMapping("/services")
    public ServiceResponse create(Authentication auth, @RequestBody CreateRequest request) {
        return serviceService.create(id(auth), request);
    }

    /** "Publish all": publishes every service and the Services page that has unpublished changes. */
    @PostMapping("/services/publish-all")
    public OverviewResponse publishAll(Authentication auth) {
        return serviceService.publishAll(id(auth));
    }

    /** The arrows of the list. Body: { "slugs": ["...", "..."] } with all services in the new order. */
    @PutMapping("/services/order")
    public OverviewResponse reorder(Authentication auth, @RequestBody OrderRequest request) {
        return serviceService.reorder(id(auth), request == null ? null : request.slugs());
    }

    /**
     * An image for any image field (service card, section photos). Sent as form-data in the part named "file".
     * The response holds the URL path to put in that field.
     */
    @PostMapping(value = "/services/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImageResponse uploadImage(Authentication auth, @RequestPart("file") byte[] file) {
        return serviceService.uploadImage(id(auth), file);
    }

    // ------------------------------------------------------------ one service

    /** The draft of one service. */
    @GetMapping("/services/{slug}")
    public ServiceResponse get(@PathVariable String slug) {
        return serviceService.get(slug);
    }

    /** Save Changes: stores the whole service as the draft. The body is the service itself. */
    @PutMapping("/services/{slug}")
    public ServiceResponse save(Authentication auth, @PathVariable String slug, @RequestBody Map<String, Object> content) {
        return serviceService.save(id(auth), slug, content);
    }

    /** The "Show on website" switch. Body: { "visible": true }. Changes the draft; goes live with the next publish. */
    @PutMapping("/services/{slug}/visibility")
    public ServiceResponse visibility(Authentication auth, @PathVariable String slug, @RequestBody VisibilityRequest request) {
        return serviceService.setVisibility(id(auth), slug, request != null && Boolean.TRUE.equals(request.visible()));
    }

    /** Deletes a service that was added from the admin panel (the original services cannot be deleted). */
    @DeleteMapping("/services/{slug}")
    public ResponseEntity<Void> delete(Authentication auth, @PathVariable String slug) {
        serviceService.delete(id(auth), slug);
        return ResponseEntity.noContent().build();
    }

    /** Publish: makes the saved draft of this service live. */
    @PostMapping("/services/{slug}/publish")
    public ServiceResponse publish(Authentication auth, @PathVariable String slug) {
        return serviceService.publish(id(auth), slug);
    }

    @GetMapping("/services/{slug}/history")
    public List<HistoryItem> history(@PathVariable String slug, @RequestParam(defaultValue = "30") int limit) {
        return serviceService.history(slug, limit);
    }

    /** Puts an earlier live version back into the draft. It goes live only after Publish. */
    @PostMapping("/services/{slug}/history/{id}/restore")
    public ServiceResponse restore(Authentication auth, @PathVariable String slug, @PathVariable Long id) {
        return serviceService.restore(id(auth), slug, id);
    }

    // ------------------------------------------------------------ the Services listing page (/services/)

    @GetMapping("/services-page")
    public ListingResponse getListing() {
        return serviceService.getListing();
    }

    @PutMapping("/services-page")
    public ListingResponse saveListing(Authentication auth, @RequestBody Map<String, Object> content) {
        return serviceService.saveListing(id(auth), content);
    }

    @PostMapping("/services-page/publish")
    public ListingResponse publishListing(Authentication auth) {
        return serviceService.publishListing(id(auth));
    }

    @GetMapping("/services-page/history")
    public List<HistoryItem> listingHistory(@RequestParam(defaultValue = "30") int limit) {
        return serviceService.listingHistory(limit);
    }

    @PostMapping("/services-page/history/{id}/restore")
    public ListingResponse restoreListing(Authentication auth, @PathVariable Long id) {
        return serviceService.restoreListing(id(auth), id);
    }

    // ------------------------------------------------------------ public website (no login)

    /** Published and visible services as cards (homepage, Services page, menus), in published order. */
    @GetMapping("/public/services")
    public List<PublicCard> publicServices() {
        return serviceService.publicServices();
    }

    /** One live service page. 404 if it is not published or is hidden. */
    @GetMapping("/public/services/hidden")
    public java.util.List<String> hiddenServiceSlugs() {
        return serviceService.hiddenServiceSlugs();
    }

    @GetMapping("/public/services/{slug}")
    public PublicService publicService(@PathVariable String slug) {
        return serviceService.publicService(slug);
    }

    /** The live Services listing page. 404 until it has been published once. */
    @GetMapping("/public/services-page")
    public PublicListing publicListing() {
        return serviceService.publicListing();
    }

    private static Long id(Authentication auth) {
        return (Long) auth.getPrincipal();
    }
}