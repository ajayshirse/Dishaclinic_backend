package com.dishaclinic.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "admins", uniqueConstraints = {
        @UniqueConstraint(name = "uk_admins_email", columnNames = "email"),
        @UniqueConstraint(name = "uk_admins_login_number", columnNames = "login_number")
})
public class Admin {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 80)
    private String fullName;

    /**
     * The unique numeric Login Number the admin signs in with (4 to 12 digits). Nullable in the database only so that rows created before this
     * column existed can be filled in by AdminAuthMigration at start-up; every account has one after that.
     */
    @Column(name = "login_number")
    private Long loginNumber;

    /**
     * The RECOVERY e-mail (it is no longer used to sign in). Always stored in lower case. Nullable: an admin may not have set one yet.
     * It is only used for OTP mails once emailVerified is true. The column was NOT NULL in older versions; AdminAuthMigration relaxes that.
     */
    @Column(length = 254)
    private String email;

    /** True only after the admin has entered the OTP that was mailed to `email`. Nullable on purpose: older rows count as not verified. */
    @Column(name = "email_verified")
    private Boolean emailVerified;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    /** A new recovery e-mail waiting for its OTP. It replaces `email` only after the OTP is verified. */
    @Column(name = "pending_email", length = 254)
    private String pendingEmail;

    /** BCrypt hash of the 6-digit OTP mailed to pendingEmail (the OTP itself is only in the e-mail). */
    @Column(name = "email_otp_hash", length = 100)
    private String emailOtpHash;

    @Column(name = "email_otp_expires_at")
    private Instant emailOtpExpiresAt;

    @Column(name = "email_otp_attempts")
    private Integer emailOtpAttempts;

    @Column(name = "email_otp_sent_at")
    private Instant emailOtpSentAt;

    /** BCrypt hash. Never returned by the API. */
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** SUPER_ADMIN (the first account that registers) or ADMIN. */
    @Column(nullable = false, length = 20)
    private String role = "ADMIN";

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    /** BCrypt hash of the 6-digit password reset OTP (the OTP itself is only in the e-mail). */
    @Column(name = "reset_otp_hash", length = 100)
    private String resetOtpHash;

    @Column(name = "reset_otp_expires_at")
    private Instant resetOtpExpiresAt;

    @Column(name = "reset_otp_attempts")
    private int resetOtpAttempts;

    @Column(name = "reset_otp_sent_at")
    private Instant resetOtpSentAt;

    /* ---- My Profile ---- */
    @Column(length = 20)
    private String phone;

    @Column(length = 80)
    private String designation;

    @Column(length = 300)
    private String bio;

    /** URL of the profile photo, e.g. /api/profile/photo/3f2a-.... The image itself is in image_data below. */
    @Column(length = 255)
    private String image;

    /** The photo itself (LONGBLOB), so no file is written to the uploads folder. Never sent to the browser as a field, only through the photo URL. */
    @Lob
    @Column(name = "image_data", columnDefinition = "LONGBLOB")
    private byte[] imageData;

    /** e.g. image/jpeg */
    @Column(name = "image_type", length = 50)
    private String imageType;

    /** Nullable on purpose: rows created before these columns existed just use the defaults below. */
    @Column(name = "notif_contact_app")
    private Boolean notifContactApp;

    @Column(name = "notif_contact_whatsapp")
    private Boolean notifContactWhatsapp;

    @Column(name = "notif_security_whatsapp")
    private Boolean notifSecurityWhatsapp;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    /** Raised when the password changes or is reset. Login tokens carry the number they were issued with, so older ones stop working. */
    @Column(name = "token_version")
    private Integer tokenVersion;

    @PrePersist
    void onCreate() { createdAt = Instant.now(); }

    public Long getId() { return id; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public Long getLoginNumber() { return loginNumber; }
    public void setLoginNumber(Long loginNumber) { this.loginNumber = loginNumber; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    /** True only when a recovery e-mail exists and its OTP was verified. */
    public boolean isEmailVerified() { return email != null && emailVerified != null && emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public void setEmailVerifiedAt(Instant emailVerifiedAt) { this.emailVerifiedAt = emailVerifiedAt; }
    public String getPendingEmail() { return pendingEmail; }
    public void setPendingEmail(String pendingEmail) { this.pendingEmail = pendingEmail; }
    public String getEmailOtpHash() { return emailOtpHash; }
    public void setEmailOtpHash(String emailOtpHash) { this.emailOtpHash = emailOtpHash; }
    public Instant getEmailOtpExpiresAt() { return emailOtpExpiresAt; }
    public void setEmailOtpExpiresAt(Instant emailOtpExpiresAt) { this.emailOtpExpiresAt = emailOtpExpiresAt; }
    public int getEmailOtpAttempts() { return emailOtpAttempts == null ? 0 : emailOtpAttempts; }
    public void setEmailOtpAttempts(int emailOtpAttempts) { this.emailOtpAttempts = emailOtpAttempts; }
    public Instant getEmailOtpSentAt() { return emailOtpSentAt; }
    public void setEmailOtpSentAt(Instant emailOtpSentAt) { this.emailOtpSentAt = emailOtpSentAt; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public String getResetOtpHash() { return resetOtpHash; }
    public void setResetOtpHash(String resetOtpHash) { this.resetOtpHash = resetOtpHash; }
    public Instant getResetOtpExpiresAt() { return resetOtpExpiresAt; }
    public void setResetOtpExpiresAt(Instant resetOtpExpiresAt) { this.resetOtpExpiresAt = resetOtpExpiresAt; }
    public int getResetOtpAttempts() { return resetOtpAttempts; }
    public void setResetOtpAttempts(int resetOtpAttempts) { this.resetOtpAttempts = resetOtpAttempts; }
    public Instant getResetOtpSentAt() { return resetOtpSentAt; }
    public void setResetOtpSentAt(Instant resetOtpSentAt) { this.resetOtpSentAt = resetOtpSentAt; }
    public Instant getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(Instant lastLoginAt) { this.lastLoginAt = lastLoginAt; }

    /** Panel preferences and theme, as JSON text. */
    @Column(name = "ui_settings", columnDefinition = "TEXT")
    private String uiSettings;

    public String getUiSettings() { return uiSettings; }
    public void setUiSettings(String uiSettings) { this.uiSettings = uiSettings; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getDesignation() { return designation; }
    public void setDesignation(String designation) { this.designation = designation; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }
    public byte[] getImageData() { return imageData; }
    public void setImageData(byte[] imageData) { this.imageData = imageData; }
    public String getImageType() { return imageType; }
    public void setImageType(String imageType) { this.imageType = imageType; }
    public boolean isNotifContactApp() { return notifContactApp == null || notifContactApp; }
    public void setNotifContactApp(boolean v) { this.notifContactApp = v; }
    public boolean isNotifContactWhatsapp() { return notifContactWhatsapp != null && notifContactWhatsapp; }
    public void setNotifContactWhatsapp(boolean v) { this.notifContactWhatsapp = v; }
    public boolean isNotifSecurityWhatsapp() { return notifSecurityWhatsapp == null || notifSecurityWhatsapp; }
    public void setNotifSecurityWhatsapp(boolean v) { this.notifSecurityWhatsapp = v; }
    public Instant getPasswordChangedAt() { return passwordChangedAt; }
    public void setPasswordChangedAt(Instant passwordChangedAt) { this.passwordChangedAt = passwordChangedAt; }
    public int getTokenVersion() { return tokenVersion == null ? 0 : tokenVersion; }
    public void bumpTokenVersion() { this.tokenVersion = getTokenVersion() + 1; }
}