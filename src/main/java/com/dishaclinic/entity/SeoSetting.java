package com.dishaclinic.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * The whole SEO Management state of the website, kept in ONE row (id = 1).
 *
 * The JSON columns hold exactly what the admin panel works with, so nested objects and arrays are never lost:
 *  - draftJson / publishedJson          the SeoStore object (schema, robots, sitemap, tracking)
 *  - pagesDraftJson / pagesPublishedJson the "Page SEO" list: [{key, label, file, title, desc, robots, canonical, ogTitle, ...}]
 *  - manifestJson                        the checked publish manifest of the last publish (what a deployment step reads)
 *
 * "live" (robotsLiveAt / sitemapLiveAt) is set only when the file was really written to the website folder. Saving or publishing
 * in the database never sets it.
 */
@Entity
@Table(name = "seo_settings")
public class SeoSetting {

    @Id
    private Long id;

    @Column(name = "draft_json", columnDefinition = "LONGTEXT", nullable = false)
    private String draftJson;

    @Column(name = "published_json", columnDefinition = "LONGTEXT")
    private String publishedJson;

    @Column(name = "pages_draft_json", columnDefinition = "LONGTEXT")
    private String pagesDraftJson;

    @Column(name = "pages_published_json", columnDefinition = "LONGTEXT")
    private String pagesPublishedJson;

    @Column(name = "manifest_json", columnDefinition = "LONGTEXT")
    private String manifestJson;

    @Column(name = "draft_updated_at")
    private Instant draftUpdatedAt;

    @Column(name = "draft_updated_by")
    private Long draftUpdatedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_by")
    private Long publishedBy;

    @Column(name = "robots_updated_at")
    private Instant robotsUpdatedAt;

    @Column(name = "robots_live_at")
    private Instant robotsLiveAt;

    @Column(name = "sitemap_updated_at")
    private Instant sitemapUpdatedAt;

    @Column(name = "sitemap_live_at")
    private Instant sitemapLiveAt;

    @Column(name = "pages_updated_at")
    private Instant pagesUpdatedAt;

    @Column(name = "pages_published_at")
    private Instant pagesPublishedAt;

    /** Optimistic lock: two admins saving at the same moment get a 409 instead of silently overwriting each other. */
    @Version
    private Long version;

    public SeoSetting() {
    }

    public SeoSetting(Long id, String draftJson) {
        this.id = id;
        this.draftJson = draftJson;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDraftJson() { return draftJson; }
    public void setDraftJson(String draftJson) { this.draftJson = draftJson; }
    public String getPublishedJson() { return publishedJson; }
    public void setPublishedJson(String publishedJson) { this.publishedJson = publishedJson; }
    public String getPagesDraftJson() { return pagesDraftJson; }
    public void setPagesDraftJson(String pagesDraftJson) { this.pagesDraftJson = pagesDraftJson; }
    public String getPagesPublishedJson() { return pagesPublishedJson; }
    public void setPagesPublishedJson(String pagesPublishedJson) { this.pagesPublishedJson = pagesPublishedJson; }
    public String getManifestJson() { return manifestJson; }
    public void setManifestJson(String manifestJson) { this.manifestJson = manifestJson; }
    public Instant getDraftUpdatedAt() { return draftUpdatedAt; }
    public void setDraftUpdatedAt(Instant draftUpdatedAt) { this.draftUpdatedAt = draftUpdatedAt; }
    public Long getDraftUpdatedBy() { return draftUpdatedBy; }
    public void setDraftUpdatedBy(Long draftUpdatedBy) { this.draftUpdatedBy = draftUpdatedBy; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
    public Long getPublishedBy() { return publishedBy; }
    public void setPublishedBy(Long publishedBy) { this.publishedBy = publishedBy; }
    public Instant getRobotsUpdatedAt() { return robotsUpdatedAt; }
    public void setRobotsUpdatedAt(Instant robotsUpdatedAt) { this.robotsUpdatedAt = robotsUpdatedAt; }
    public Instant getRobotsLiveAt() { return robotsLiveAt; }
    public void setRobotsLiveAt(Instant robotsLiveAt) { this.robotsLiveAt = robotsLiveAt; }
    public Instant getSitemapUpdatedAt() { return sitemapUpdatedAt; }
    public void setSitemapUpdatedAt(Instant sitemapUpdatedAt) { this.sitemapUpdatedAt = sitemapUpdatedAt; }
    public Instant getSitemapLiveAt() { return sitemapLiveAt; }
    public void setSitemapLiveAt(Instant sitemapLiveAt) { this.sitemapLiveAt = sitemapLiveAt; }
    public Instant getPagesUpdatedAt() { return pagesUpdatedAt; }
    public void setPagesUpdatedAt(Instant pagesUpdatedAt) { this.pagesUpdatedAt = pagesUpdatedAt; }
    public Instant getPagesPublishedAt() { return pagesPublishedAt; }
    public void setPagesPublishedAt(Instant pagesPublishedAt) { this.pagesPublishedAt = pagesPublishedAt; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
