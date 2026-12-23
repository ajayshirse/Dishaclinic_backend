package com.dishaclinic.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** One line of an admin's profile history (sign-ins, profile and security changes). Shown in My Profile. */
@Entity
@Table(name = "profile_activity", indexes = @Index(name = "idx_profile_activity_admin_time", columnList = "admin_id, created_at"))
public class ProfileActivity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_id", nullable = false)
    private Long adminId;

    @Column(nullable = false, length = 255)
    private String description;

    /** Sign-in, Account, Security or Notifications. */
    @Column(nullable = false, length = 30)
    private String category;

    /** Success, Failed or Pending. */
    @Column(nullable = false, length = 20)
    private String status;

    @Column(length = 120)
    private String device;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getAdminId() { return adminId; }
    public void setAdminId(Long adminId) { this.adminId = adminId; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDevice() { return device; }
    public void setDevice(String device) { this.device = device; }
    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }
    public Instant getCreatedAt() { return createdAt; }
}