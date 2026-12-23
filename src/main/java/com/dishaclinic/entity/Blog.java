package com.dishaclinic.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

/**
 * One blog article (/blogs/{slug}/).
 * The whole article (title, category, date, card, hero, sections, sidebar ...) is stored as one JSON document, twice:
 * draftContent is what the admin is editing, publishedContent is what the website shows.
 * The columns next to the JSON are copies of the values the lists need (title, category, date, visible), kept in step by the service class.
 * The table is called blog_posts (not "blog") so that an old table from an earlier version of the project can never get in the way.
 */
@Entity
@Table(name = "blog_posts", uniqueConstraints = @UniqueConstraint(name = "uk_blog_posts_slug", columnNames = "slug"))
public class Blog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The article address /blogs/{slug}/ - never changes after the article is created. */
    @Column(nullable = false, length = 120)
    private String slug;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(nullable = false, length = 100)
    private String category;

    /** The publish date of the draft (the admin types it as "18 Nov 2026"). Used to put the newest article first. */
    @Column(name = "draft_date", nullable = false)
    private LocalDate draftDate;

    @Column(name = "draft_visible", nullable = false)
    private boolean draftVisible;

    /** True for articles added from the admin panel. Only these can be deleted. */
    @Column(name = "added_by_admin", nullable = false)
    private boolean addedByAdmin;

    /** True when the draft is different from what is live (Draft), false when they match (Published). */
    @Column(name = "unpublished_changes", nullable = false)
    private boolean unpublishedChanges = true;

    @Column(name = "draft_updated_at")
    private Instant draftUpdatedAt;

    /** Null until the article is published for the first time. */
    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_visible")
    private Boolean publishedVisible;

    @Column(name = "published_date")
    private LocalDate publishedDate;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "draft_content", nullable = false)
    private Map<String, Object> draftContent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "published_content")
    private Map<String, Object> publishedContent;

    public Long getId() { return id; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public LocalDate getDraftDate() { return draftDate; }
    public void setDraftDate(LocalDate draftDate) { this.draftDate = draftDate; }
    public boolean isDraftVisible() { return draftVisible; }
    public void setDraftVisible(boolean draftVisible) { this.draftVisible = draftVisible; }
    public boolean isAddedByAdmin() { return addedByAdmin; }
    public void setAddedByAdmin(boolean addedByAdmin) { this.addedByAdmin = addedByAdmin; }
    public boolean isUnpublishedChanges() { return unpublishedChanges; }
    public void setUnpublishedChanges(boolean unpublishedChanges) { this.unpublishedChanges = unpublishedChanges; }
    public Instant getDraftUpdatedAt() { return draftUpdatedAt; }
    public void setDraftUpdatedAt(Instant draftUpdatedAt) { this.draftUpdatedAt = draftUpdatedAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }
    public Boolean getPublishedVisible() { return publishedVisible; }
    public void setPublishedVisible(Boolean publishedVisible) { this.publishedVisible = publishedVisible; }
    public LocalDate getPublishedDate() { return publishedDate; }
    public void setPublishedDate(LocalDate publishedDate) { this.publishedDate = publishedDate; }
    public Instant getCreatedAt() { return createdAt; }
    public Map<String, Object> getDraftContent() { return draftContent; }
    public void setDraftContent(Map<String, Object> draftContent) { this.draftContent = draftContent; }
    public Map<String, Object> getPublishedContent() { return publishedContent; }
    public void setPublishedContent(Map<String, Object> publishedContent) { this.publishedContent = publishedContent; }
}
