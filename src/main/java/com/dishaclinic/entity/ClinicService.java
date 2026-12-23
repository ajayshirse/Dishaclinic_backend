package com.dishaclinic.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;

/**
 * One service page of the website (Piles, Fissure, Fistula ...).
 * The whole service (name, visible, order, website card and its 20 sections) is stored as one JSON document, twice:
 * draftContent is what the admin is editing, publishedContent is what the website shows.
 * The few columns next to the JSON are copies of the values the lists need (name, visible, order), kept in step by the service class.
 */
@Entity
@Table(name = "clinic_services", uniqueConstraints = @UniqueConstraint(name = "uk_clinic_services_slug", columnNames = "slug"))
public class ClinicService {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The page address /services/{slug}/ - never changes after the service is created. */
    @Column(nullable = false, length = 120)
    private String slug;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "draft_visible", nullable = false)
    private boolean draftVisible;

    @Column(name = "draft_order", nullable = false)
    private int draftOrder;

    /** True for services added from the admin panel. Only these can be deleted. */
    @Column(name = "added_by_admin", nullable = false)
    private boolean addedByAdmin;

    /** True when the draft is different from what is live (Draft), false when they match (Published). */
    @Column(name = "unpublished_changes", nullable = false)
    private boolean unpublishedChanges = true;

    @Column(name = "draft_updated_at")
    private Instant draftUpdatedAt;

    /** Null until the service is published for the first time. */
    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_visible")
    private Boolean publishedVisible;

    @Column(name = "published_order")
    private Integer publishedOrder;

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
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isDraftVisible() { return draftVisible; }
    public void setDraftVisible(boolean draftVisible) { this.draftVisible = draftVisible; }
    public int getDraftOrder() { return draftOrder; }
    public void setDraftOrder(int draftOrder) { this.draftOrder = draftOrder; }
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
    public Integer getPublishedOrder() { return publishedOrder; }
    public void setPublishedOrder(Integer publishedOrder) { this.publishedOrder = publishedOrder; }
    public Instant getCreatedAt() { return createdAt; }
    public Map<String, Object> getDraftContent() { return draftContent; }
    public void setDraftContent(Map<String, Object> draftContent) { this.draftContent = draftContent; }
    public Map<String, Object> getPublishedContent() { return publishedContent; }
    public void setPublishedContent(Map<String, Object> publishedContent) { this.publishedContent = publishedContent; }
}