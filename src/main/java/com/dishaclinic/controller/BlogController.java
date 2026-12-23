package com.dishaclinic.controller;

import com.dishaclinic.service.BlogService;
import com.dishaclinic.service.BlogService.BlogResponse;
import com.dishaclinic.service.BlogService.CreateRequest;
import com.dishaclinic.service.BlogService.HistoryItem;
import com.dishaclinic.service.BlogService.ImageResponse;
import com.dishaclinic.service.BlogService.ListingResponse;
import com.dishaclinic.service.BlogService.OverviewResponse;
import com.dishaclinic.service.BlogService.PublicCard;
import com.dishaclinic.service.BlogService.PublicListing;
import com.dishaclinic.service.BlogService.PublicPost;
import com.dishaclinic.service.BlogService.VisibilityRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Blogs module. The admin calls /api/blogs/** and /api/blogs-page/** (signed in; the admin id comes from the login cookie,
 * never from the request). The public website calls GET /api/public/blogs, /api/public/blogs/{slug} and
 * /api/public/blogs-page, which need no login and only ever return the published copies.
 */
@RestController
@RequestMapping("/api")
public class BlogController {

    @Autowired
    private BlogService blogService;

    // ------------------------------------------------------------ the blog list

    /** Overview: every article with its status, the categories in use, plus the status of the Blogs listing page. */
    @GetMapping("/blogs")
    public OverviewResponse overview() {
        return blogService.overview();
    }

    /** "Add blog article": creates a new hidden article with the usual sections ready to fill. Body: { "title": "...", "slug": "optional" } */
    @PostMapping("/blogs")
    public BlogResponse create(Authentication auth, @RequestBody CreateRequest request) {
        return blogService.create(id(auth), request);
    }

    /** "Publish all": publishes every article and the Blogs page that has unpublished changes. */
    @PostMapping("/blogs/publish-all")
    public OverviewResponse publishAll(Authentication auth) {
        return blogService.publishAll(id(auth));
    }

    /**
     * An image for any image field (thumbnail, hero image). Sent as form-data in the part named "file".
     * The response holds the URL path to put in that field.
     */
    @PostMapping(value = "/blogs/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImageResponse uploadImage(Authentication auth, @RequestPart("file") byte[] file) {
        return blogService.uploadImage(id(auth), file);
    }

    // ------------------------------------------------------------ one article

    /** The draft of one article. */
    @GetMapping("/blogs/{slug}")
    public BlogResponse get(@PathVariable String slug) {
        return blogService.get(slug);
    }

    /** Save Changes: stores the whole article as the draft. The body is the article itself. */
    @PutMapping("/blogs/{slug}")
    public BlogResponse save(Authentication auth, @PathVariable String slug, @RequestBody Map<String, Object> content) {
        return blogService.save(id(auth), slug, content);
    }

    /** The "Show on website" switch. Body: { "visible": true }. Changes the draft; goes live with the next publish. */
    @PutMapping("/blogs/{slug}/visibility")
    public BlogResponse visibility(Authentication auth, @PathVariable String slug, @RequestBody VisibilityRequest request) {
        return blogService.setVisibility(id(auth), slug, request != null && Boolean.TRUE.equals(request.visible()));
    }

    /** Deletes an article that was added from the admin panel (the original articles can only be hidden). */
    @DeleteMapping("/blogs/{slug}")
    public ResponseEntity<Void> delete(Authentication auth, @PathVariable String slug) {
        blogService.delete(id(auth), slug);
        return ResponseEntity.noContent().build();
    }

    /** Publish: makes the saved draft of this article live. */
    @PostMapping("/blogs/{slug}/publish")
    public BlogResponse publish(Authentication auth, @PathVariable String slug) {
        return blogService.publish(id(auth), slug);
    }

    @GetMapping("/blogs/{slug}/history")
    public List<HistoryItem> history(@PathVariable String slug, @RequestParam(defaultValue = "30") int limit) {
        return blogService.history(slug, limit);
    }

    /** Puts an earlier live version back into the draft. It goes live only after Publish. */
    @PostMapping("/blogs/{slug}/history/{id}/restore")
    public BlogResponse restore(Authentication auth, @PathVariable String slug, @PathVariable Long id) {
        return blogService.restore(id(auth), slug, id);
    }

    // ------------------------------------------------------------ the Blogs listing page (/blogs/)

    @GetMapping("/blogs-page")
    public ListingResponse getListing() {
        return blogService.getListing();
    }

    @PutMapping("/blogs-page")
    public ListingResponse saveListing(Authentication auth, @RequestBody Map<String, Object> content) {
        return blogService.saveListing(id(auth), content);
    }

    @PostMapping("/blogs-page/publish")
    public ListingResponse publishListing(Authentication auth) {
        return blogService.publishListing(id(auth));
    }

    @GetMapping("/blogs-page/history")
    public List<HistoryItem> listingHistory(@RequestParam(defaultValue = "30") int limit) {
        return blogService.listingHistory(limit);
    }

    @PostMapping("/blogs-page/history/{id}/restore")
    public ListingResponse restoreListing(Authentication auth, @PathVariable Long id) {
        return blogService.restoreListing(id(auth), id);
    }

    // ------------------------------------------------------------ public website (no login)

    /** Published and visible articles as cards, newest first. Optional: ?category=Guides */
    @GetMapping("/public/blogs")
    public List<PublicCard> publicBlogs(@RequestParam(required = false) String category) {
        return blogService.publicBlogs(category);
    }

    /** One live article, with the cards of its related articles. 404 if it is not published or is hidden. */
    @GetMapping("/public/blogs/hidden")
    public java.util.List<String> hiddenBlogSlugs() {
        return blogService.hiddenBlogSlugs();
    }

    @GetMapping("/public/blogs/{slug}")
    public PublicPost publicPost(@PathVariable String slug) {
        return blogService.publicPost(slug);
    }

    /** The live Blogs listing page. 404 until it has been published once. */
    @GetMapping("/public/blogs-page")
    public PublicListing publicListing() {
        return blogService.publicListing();
    }

    private static Long id(Authentication auth) {
        return (Long) auth.getPrincipal();
    }
}