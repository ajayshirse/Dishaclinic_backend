package com.dishaclinic.service;

import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * SEO Management: schema (JSON-LD), robots.txt, XML sitemap, analytics/tracking and the Page SEO list, each with a saved DRAFT and a
 * PUBLISHED copy in the database. Every method returns the JSON object the admin panel (seo-api.js) expects.
 *
 * Publishing here means "the draft becomes the published configuration in the database". robots.txt / sitemap.xml are written to a
 * website folder only when app.seo.web-root is configured, and the "written" flags tell the truth about that.
 */
public interface SeoService {

    /* ---------------- /api/seo/config ---------------- */

    /** {ok, draft, published, files:{robots:{live,updatedAt,...}, sitemap:{live,updatedAt,...}}, ...}. Creates the row on first use. */
    Map<String, Object> getConfig();

    /** Saves the complete draft (SeoStore.d). The published copy is not touched. {ok, updatedAt}. */
    Map<String, Object> saveDraft(Long adminId, Map<String, Object> draft);

    /** Checks the saved draft and promotes it to published. body = {manifest}. {ok, publishedAt, written:{robots,sitemap,schema,tracking}}. */
    Map<String, Object> publish(Long adminId, Map<String, Object> body);

    /* ---------------- /api/seo/files ---------------- */

    /** kind = "robots" or "sitemap". body = {content, source?, opts?}. Saves into the draft after validating. {ok, url, updatedAt}. */
    Map<String, Object> saveFile(Long adminId, String kind, Map<String, Object> body);

    /** Builds the recommended robots.txt, stores it as the draft robots.txt (source "generated"). body = {siteUrl?}. */
    Map<String, Object> generateRobots(Long adminId, Map<String, Object> body);

    /** body = {url}. Asks the URL (only public http/https addresses) and reports the real status. {ok, status}. */
    Map<String, Object> probe(Map<String, Object> body);

    /* ---------------- /api/seo/pages (Page SEO) ---------------- */

    /** {ok, draft:[record + status], published:[record + status], ...}. */
    Map<String, Object> listPages();

    /** {ok, draft: record or null, published: record or null}. 404 when the key is in neither. */
    Map<String, Object> getPage(String key);

    /** Creates or updates one page record in the draft list. */
    Map<String, Object> savePage(Long adminId, String key, Map<String, Object> record);

    /** Saves the complete Page SEO list as the draft (also the way to load the admin panel's list the first time). */
    Map<String, Object> savePages(Long adminId, List<Map<String, Object>> records);

    /** Published Page SEO records, read by the public website (no login). */
    List<Map<String, Object>> publishedPages();

    /** A failure the API reports with a status code and a message (and, for validation, the list of problems). */
    class SeoException extends RuntimeException {

        private final HttpStatus status;
        private final transient List<String> errors;

        public SeoException(HttpStatus status, String message) {
            this(status, message, null);
        }

        public SeoException(HttpStatus status, String message, List<String> errors) {
            super(message);
            this.status = status;
            this.errors = errors == null ? new ArrayList<>() : new ArrayList<>(errors);
        }

        public HttpStatus getStatus() { return status; }
        public List<String> getErrors() { return errors; }
    }
}
