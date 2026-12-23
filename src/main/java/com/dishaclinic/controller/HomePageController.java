package com.dishaclinic.controller;

import com.dishaclinic.service.HomePageService;
import com.dishaclinic.service.HomePageService.HistoryItem;
import com.dishaclinic.service.HomePageService.HomePageResponse;
import com.dishaclinic.service.HomePageService.ImageResponse;
import com.dishaclinic.service.HomePageService.PublicHomePage;
import com.dishaclinic.service.HomePageService.SaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Homepage Builder. The admin calls /api/homepage/** (signed in; the admin id comes from the login cookie, never from the request).
 * The public website calls GET /api/public/homepage, which needs no login and only ever returns the published copy.
 */
@RestController
@RequestMapping("/api")
public class HomePageController {

    @Autowired
    private HomePageService homePageService;

    /** The draft the admin is editing. status "Empty" means nothing is saved yet. */
    @GetMapping("/homepage")
    public HomePageResponse get() {
        return homePageService.getDraft();
    }

    /** Save Changes: stores all 14 sections as the draft. */
    @PutMapping("/homepage")
    public HomePageResponse save(Authentication auth, @RequestBody SaveRequest request) {
        return homePageService.saveDraft(id(auth), request);
    }

    /** Publish: makes the saved draft live on the website. */
    @PostMapping("/homepage/publish")
    public HomePageResponse publish(Authentication auth) {
        return homePageService.publish(id(auth));
    }

    @GetMapping("/homepage/history")
    public List<HistoryItem> history(@RequestParam(defaultValue = "30") int limit) {
        return homePageService.history(limit);
    }

    /** Puts an earlier live version back into the draft. It goes live only after Publish. */
    @PostMapping("/homepage/history/{id}/restore")
    public HomePageResponse restore(Authentication auth, @PathVariable Long id) {
        return homePageService.restore(id(auth), id);
    }

    /**
     * An image for any image field (hero banner, doctor photo, product photos ...). Sent as form-data in the part named "file".
     * The response holds the URL path to put in that field.
     */
    @PostMapping(value = "/homepage/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImageResponse uploadImage(Authentication auth, @RequestPart("file") byte[] file) {
        return homePageService.uploadImage(id(auth), file);
    }

    /** Public, for the website. 404 until the homepage has been published once. */
    @GetMapping("/public/homepage")
    public PublicHomePage published() {
        return homePageService.getPublished();
    }

    private static Long id(Authentication auth) {
        return (Long) auth.getPrincipal();
    }
}