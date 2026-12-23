package com.dishaclinic.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One line of the content history (Saved draft, Published, Restored). Used by the Homepage Builder now,
 * and by the Dashboard's Recent activity and the other modules later.
 * A "Published" line also keeps the sections that were live before it, so that version can be restored to the draft.
 */
@Entity
@Table(name = "content_history", indexes = @Index(name = "idx_content_history_unit_time", columnList = "unit, created_at"))
public class ContentHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** What was changed: "home" for the homepage (later "svc:<slug>", "post:<slug>" ...). */
    @Column(nullable = false, length = 80)
    private String unit;

    /** Label shown in the activity list, e.g. "Homepage". */
    @Column(nullable = false, length = 80)
    private String module;

    /** Draft, Published or Restored. */
    @Column(nullable = false, length = 20)
    private String action;

    @Column(nullable = false, length = 255)
    private String description;

    @Column(name = "admin_id")
    private Long adminId;

    @Column(name = "created_by", length = 120)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Previous published sections (id, visible, data), only on Published lines and only for the latest few. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "snapshot")
    private List<Map<String, Object>> snapshot;

    public Long getId() { return id; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public String getModule() { return module; }
    public void setModule(String module) { this.module = module; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public List<Map<String, Object>> getSnapshot() { return snapshot; }
    public void setSnapshot(List<Map<String, Object>> snapshot) { this.snapshot = snapshot; }
}