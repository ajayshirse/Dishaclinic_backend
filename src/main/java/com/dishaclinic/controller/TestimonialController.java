package com.dishaclinic.controller;

import com.dishaclinic.service.TestimonialService;
import com.dishaclinic.service.TestimonialService.Item;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Testimonials API.
 * <pre>
 * GET  /api/testimonials/draft       saved draft set                      (admin, JWT cookie)
 * PUT  /api/testimonials/draft       body: Item[]  replaces the draft set (admin)
 * POST /api/testimonials/publish     copies draft -> published            (admin)
 * GET  /api/testimonials/published   published set                        (admin)
 * GET  /api/public/testimonials      published + visible, displayOrder    (public, no login; see SecurityConfig)
 * </pre>
 * Item = { id, reviewerName, reviewText, rating, reviewDate, status, visible, displayOrder }.
 * Validation errors are thrown by the service as ResponseStatusException (400) and come back as the usual JSON with "message".
 */
@RestController
@RequestMapping("/api")
public class TestimonialController {

    @Autowired
    private TestimonialService service;

    @GetMapping("/testimonials/draft")
    public List<Item> draft() {
        return service.getDraft();
    }

    @PutMapping("/testimonials/draft")
    public List<Item> saveDraft(@RequestBody List<Item> body) {
        return service.saveDraft(body);
    }

    @PostMapping("/testimonials/publish")
    public List<Item> publish() {
        return service.publish();
    }

    @GetMapping("/testimonials/published")
    public List<Item> published() {
        return service.getPublished();
    }

    /** For the public website: only Published + Visible reviews, in display order. Cached for a minute. */
    @GetMapping("/public/testimonials")
    public ResponseEntity<List<Item>> publicList() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic())
                .body(service.getPublic());
    }

    /* ---- a body that is missing or is not valid JSON of the right shape ---- */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e, HttpServletRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();   // same shape as Spring Boot's own error JSON
        body.put("timestamp", Instant.now().toString());
        body.put("status", HttpStatus.BAD_REQUEST.value());
        body.put("error", HttpStatus.BAD_REQUEST.getReasonPhrase());
        body.put("message", "The request body is missing or not valid. Send a JSON array of testimonials; rating must be a number "
                + "and reviewDate must be yyyy-MM-dd.");
        body.put("path", request.getRequestURI());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }
}
