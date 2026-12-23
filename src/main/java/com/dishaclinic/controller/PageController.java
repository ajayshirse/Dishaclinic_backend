package com.dishaclinic.controller;

import com.dishaclinic.service.PageService;
import com.dishaclinic.service.PageService.HistoryItem;
import com.dishaclinic.service.PageService.ImageResponse;
import com.dishaclinic.service.PageService.OverviewResponse;
import com.dishaclinic.service.PageService.PageResponse;
import com.dishaclinic.service.PageService.PublicPage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Page Management. {slug} is one of: about, contact, booking, privacy, terms.
 * The admin calls /api/pages/** (signed in; the admin id comes from the login cookie, never from the request).
 * The public website calls GET /api/public/pages/{slug}, which needs no login and only ever returns the published copy.
 */
@RestController
@RequestMapping("/api")
public class PageController {

    @Autowired
    private PageService pageService;

    /** All five pages with their status (Empty / Draft / Published). */
    @GetMapping("/pages")
    public OverviewResponse overview() {
        return pageService.overview();
    }

    /** "Publish all": publishes every page that has unpublished changes. */
    @PostMapping("/pages/publish-all")
    public OverviewResponse publishAll(Authentication auth) {
        return pageService.publishAll(id(auth));
    }

    /**
     * An image for any image field (doctor photo, certificate, gallery ...). Sent as form-data in the part named "file".
     * The response holds the URL path to put in that field.
     */
    @PostMapping(value = "/pages/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImageResponse uploadImage(Authentication auth, @RequestPart("file") byte[] file) {
        return pageService.uploadImage(id(auth), file);
    }

    /** The draft the admin is editing. status "Empty" means nothing is saved yet. */
    @GetMapping("/pages/{slug}")
    public PageResponse get(@PathVariable String slug) {
        return pageService.getDraft(slug);
    }

    /** Save Changes: stores the whole page as the draft. The body is the page content itself. */
    @PutMapping("/pages/{slug}")
    public PageResponse save(Authentication auth, @PathVariable String slug, @RequestBody Map<String, Object> content) {
        return pageService.saveDraft(id(auth), slug, content);
    }

    /** Publish page: makes the saved draft live on the website. */
    @PostMapping("/pages/{slug}/publish")
    public PageResponse publish(Authentication auth, @PathVariable String slug) {
        return pageService.publish(id(auth), slug);
    }

    @GetMapping("/pages/{slug}/history")
    public List<HistoryItem> history(@PathVariable String slug, @RequestParam(defaultValue = "30") int limit) {
        return pageService.history(slug, limit);
    }

    /** Puts an earlier live version back into the draft. It goes live only after Publish. */
    @PostMapping("/pages/{slug}/history/{id}/restore")
    public PageResponse restore(Authentication auth, @PathVariable String slug, @PathVariable Long id) {
        return pageService.restore(id(auth), slug, id);
    }

    /** Public, for the website. 404 until the page has been published once. */
    @GetMapping("/public/pages/{slug}")
    public PublicPage published(@PathVariable String slug) {
        return pageService.getPublished(slug);
    }

    private static Long id(Authentication auth) {
        return (Long) auth.getPrincipal();
    }
}