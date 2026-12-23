package com.dishaclinic.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;

/**
 * One editable website page.
 * - The Homepage is the row with slug "home"; its sections live in PageSection (Homepage Builder).
 * - The pages of Page Management (about, contact, booking, privacy, terms) keep their whole content as one JSON document:
 *   draftContent is what the admin is editing, publishedContent is what the website shows.
 */
@Entity
@Table(name = "pages", uniqueConstraints = @UniqueConstraint(name = "uk_pages_slug", columnNames = "slug"))
public class Page {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String slug;

    @Column(nullable = false, length = 120)
    private String name;

    /** True when the saved draft is different from what is live on the website (Draft), false when they match (Published). */
    @Column(name = "unpublished_changes", nullable = false)
    private boolean unpublishedChanges = true;

    @Column(name = "draft_updated_at")
    private Instant draftUpdatedAt;

    /** Null until the page is published for the first time. */
    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Page Management only. Null until the first save / first publish. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "draft_content")
    private Map<String, Object> draftContent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "published_content")
    private Map<String, Object> publishedContent;

    public Long getId() { return id; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isUnpublishedChanges() { return unpublishedChanges; }
    public void setUnpublishedChanges(boolean unpublishedChanges) { this.unpublishedChanges = unpublishedChanges; }
    public Instant getDraftUpdatedAt() { return draftUpdatedAt; }
    public void setDraftUpdatedAt(Instant draftUpdatedAt) { this.draftUpdatedAt = draftUpdatedAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Map<String, Object> getDraftContent() { return draftContent; }
    public void setDraftContent(Map<String, Object> draftContent) { this.draftContent = draftContent; }
    public Map<String, Object> getPublishedContent() { return publishedContent; }
    public void setPublishedContent(Map<String, Object> publishedContent) { this.publishedContent = publishedContent; }
}