package com.dishaclinic.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One section of a page (for the homepage: hero, stats, about ...).
 * Every section keeps two copies: the draft (what the admin is editing) and the published copy (what the website shows).
 * The section content is stored as JSON exactly as the admin panel sends it.
 */
@Entity
@Table(name = "page_sections",
        uniqueConstraints = @UniqueConstraint(name = "uk_page_sections_key", columnNames = {"page_id", "section_key"}))
public class PageSection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "page_id", nullable = false)
    private Long pageId;

    /** hero, stats, about, surgeon, spec, laser, atclinic, pguide, journey, herbal, reviews, visit, faq, cta */
    @Column(name = "section_key", nullable = false, length = 40)
    private String sectionKey;

    @Column(name = "draft_position", nullable = false)
    private Integer draftPosition;

    @Column(name = "draft_visible", nullable = false)
    private boolean draftVisible = true;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "draft_data", nullable = false)
    private Map<String, Object> draftData = new LinkedHashMap<>();

    /** The three published_* columns stay null until the page is published for the first time. */
    @Column(name = "published_position")
    private Integer publishedPosition;

    @Column(name = "published_visible")
    private Boolean publishedVisible;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "published_data")
    private Map<String, Object> publishedData;

    public Long getId() { return id; }
    public Long getPageId() { return pageId; }
    public void setPageId(Long pageId) { this.pageId = pageId; }
    public String getSectionKey() { return sectionKey; }
    public void setSectionKey(String sectionKey) { this.sectionKey = sectionKey; }
    public Integer getDraftPosition() { return draftPosition; }
    public void setDraftPosition(Integer draftPosition) { this.draftPosition = draftPosition; }
    public boolean isDraftVisible() { return draftVisible; }
    public void setDraftVisible(boolean draftVisible) { this.draftVisible = draftVisible; }
    public Map<String, Object> getDraftData() { return draftData; }
    public void setDraftData(Map<String, Object> draftData) { this.draftData = draftData; }
    public Integer getPublishedPosition() { return publishedPosition; }
    public void setPublishedPosition(Integer publishedPosition) { this.publishedPosition = publishedPosition; }
    public Boolean getPublishedVisible() { return publishedVisible; }
    public void setPublishedVisible(Boolean publishedVisible) { this.publishedVisible = publishedVisible; }
    public Map<String, Object> getPublishedData() { return publishedData; }
    public void setPublishedData(Map<String, Object> publishedData) { this.publishedData = publishedData; }
}