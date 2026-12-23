package com.dishaclinic.controller;

import com.dishaclinic.dto.request.SeoPageRequest;
import com.dishaclinic.dto.response.SeoPageResponse;
import com.dishaclinic.service.SeoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SEO Management API (admin only).
 *
 * No path is listed as public in SecurityConfig, so every /api/seo/** call needs the normal admin login cookie and answers 401 without it.
 * The first six endpoints are the ones seo-api.js already defines; the /pages endpoints keep the "Page SEO" list (titles, descriptions,
 * robots, canonical, social sharing) in the database too.
 */
@RestController
@RequestMapping("/api")
public class SeoController {

    private static final Logger log = LoggerFactory.getLogger(SeoController.class);

    private final SeoService seoService;

    public SeoController(SeoService seoService) {
        this.seoService = seoService;
    }

    /* ---------------- configuration: draft + published ---------------- */

    @GetMapping("/seo/config")
    public Map<String, Object> config() {
        return seoService.getConfig();
    }

    @PutMapping("/seo/config/draft")
    public Map<String, Object> saveDraft(Authentication auth, @RequestBody Map<String, Object> draft) {
        return seoService.saveDraft(adminId(auth), draft);
    }

    /** The body is {manifest}. It may be left out; the saved draft is what gets published either way. */
    @PostMapping("/seo/config/publish")
    public Map<String, Object> publish(Authentication auth, @RequestBody(required = false) Map<String, Object> body) {
        return seoService.publish(adminId(auth), body);
    }

    /* ---------------- robots.txt, sitemap.xml ---------------- */

    @PutMapping("/seo/files/robots.txt")
    public Map<String, Object> saveRobots(Authentication auth, @RequestBody Map<String, Object> body) {
        return seoService.saveFile(adminId(auth), "robots", body);
    }

    @PutMapping("/seo/files/sitemap.xml")
    public Map<String, Object> saveSitemap(Authentication auth, @RequestBody Map<String, Object> body) {
        return seoService.saveFile(adminId(auth), "sitemap", body);
    }

    /** Builds the recommended robots.txt and saves it as the draft. The body ({siteUrl}) is optional. */
    @PostMapping("/seo/files/robots.txt/generate")
    public Map<String, Object> generateRobots(Authentication auth, @RequestBody(required = false) Map<String, Object> body) {
        return seoService.generateRobots(adminId(auth), body);
    }

    @PostMapping("/seo/files/probe")
    public Map<String, Object> probe(@RequestBody Map<String, Object> body) {
        return seoService.probe(body);
    }

    /* ---------------- Page SEO ---------------- */

    @GetMapping("/seo/pages")
    public Map<String, Object> pages() {
        return seoService.listPages();
    }

    @GetMapping("/seo/pages/{key}")
    public Map<String, Object> page(@PathVariable String key) {
        return seoService.getPage(key);
    }

    @PutMapping("/seo/pages/{key}")
    public Map<String, Object> savePage(Authentication auth, @PathVariable String key, @RequestBody SeoPageRequest request) {
        return seoService.savePage(adminId(auth), key, request.toMap());
    }

    @PutMapping("/seo/pages")
    public Map<String, Object> savePages(Authentication auth, @RequestBody List<SeoPageRequest> requests) {
        List<Map<String, Object>> records = requests.stream().map(r -> r == null ? null : r.toMap()).toList();
        return seoService.savePages(adminId(auth), records);
    }

    /* ---------------- public website (no login) ---------------- */

    /** Published Page SEO. SecurityConfig already allows GET /api/public/**. */
    @GetMapping("/public/seo/pages")
    public List<SeoPageResponse> publishedPages() {
        return seoService.publishedPages().stream().map(SeoPageResponse::from).toList();
    }

    /* ---------------- errors: always a status code and {ok:false, error, errors[]} ---------------- */

    @ExceptionHandler(SeoService.SeoException.class)
    public ResponseEntity<Map<String, Object>> seoError(SeoService.SeoException e) {
        return fail(e.getStatus(), e.getMessage(), e.getErrors());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> badBody(HttpMessageNotReadableException e) {
        return fail(HttpStatus.BAD_REQUEST, "The request body is missing or is not valid JSON of the expected shape.", null);
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, Object>> conflict(ObjectOptimisticLockingFailureException e) {
        return fail(HttpStatus.CONFLICT, "The SEO settings were changed by someone else a moment ago. Reload and try again.", null);
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>> database(DataAccessException e) {
        log.error("SEO database error", e);
        return fail(HttpStatus.INTERNAL_SERVER_ERROR, "The database could not save or read the SEO settings.", null);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, Object>> unexpected(RuntimeException e) {
        if (e instanceof ResponseStatusException r) return fail(HttpStatus.valueOf(r.getStatusCode().value()), r.getReason(), null);
        log.error("SEO request failed", e);
        return fail(HttpStatus.INTERNAL_SERVER_ERROR, "The SEO request failed. Please try again.", null);
    }

    private static ResponseEntity<Map<String, Object>> fail(HttpStatus status, String message, List<String> errors) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", false);
        body.put("status", status.value());
        body.put("error", message == null ? status.getReasonPhrase() : message);
        body.put("errors", errors == null ? List.of() : errors);
        return ResponseEntity.status(status).body(body);
    }

    private static Long adminId(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof Long id) return id;
        throw new SeoService.SeoException(HttpStatus.UNAUTHORIZED, "Please sign in to continue.");
    }
}
