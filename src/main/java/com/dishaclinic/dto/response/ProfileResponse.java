package com.dishaclinic.dto.response;

import com.dishaclinic.entity.Admin;

import java.time.Instant;

public class ProfileResponse {

    private final Long id;
    private final String name;
    /** Read-only. The number the admin signs in with. */
    private final String loginNumber;
    /** The recovery email. Same value as `recoveryEmail` (kept so existing clients keep working). */
    private final String email;
    private final String recoveryEmail;
    private final boolean emailVerified;
    private final Instant emailVerifiedAt;
    /** NOT_SET, UNVERIFIED or VERIFIED. */
    private final String recoveryEmailStatus;
    /** A new recovery email that is waiting for its OTP (it is not saved as the recovery email until verified), or null. */
    private final String pendingEmail;
    private final Instant pendingEmailExpiresAt;
    private final String role;
    private final String designation;
    private final String phone;
    private final String bio;
    private final String image;
    private final boolean contactApp;
    private final boolean contactWhatsapp;
    private final boolean securityWhatsapp;
    private final Instant passwordChangedAt;
    private final Instant createdAt;
    private final Instant lastLoginAt;

    public ProfileResponse(Admin a) {
        this.id = a.getId();
        this.name = a.getFullName();
        this.loginNumber = a.getLoginNumber() == null ? null : String.valueOf(a.getLoginNumber());
        this.email = a.getEmail();
        this.recoveryEmail = a.getEmail();
        this.emailVerified = a.isEmailVerified();
        this.emailVerifiedAt = a.isEmailVerified() ? a.getEmailVerifiedAt() : null;
        this.recoveryEmailStatus = a.getEmail() == null ? "NOT_SET" : a.isEmailVerified() ? "VERIFIED" : "UNVERIFIED";
        this.pendingEmail = a.getPendingEmail();
        this.pendingEmailExpiresAt = a.getPendingEmail() == null ? null : a.getEmailOtpExpiresAt();
        this.role = a.getRole();
        this.designation = a.getDesignation();
        this.phone = a.getPhone();
        this.bio = a.getBio();
        this.image = a.getImage();
        this.contactApp = a.isNotifContactApp();
        this.contactWhatsapp = a.isNotifContactWhatsapp();
        this.securityWhatsapp = a.isNotifSecurityWhatsapp();
        this.passwordChangedAt = a.getPasswordChangedAt();
        this.createdAt = a.getCreatedAt();
        this.lastLoginAt = a.getLastLoginAt();
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getLoginNumber() { return loginNumber; }
    public String getEmail() { return email; }
    public String getRecoveryEmail() { return recoveryEmail; }
    public boolean isEmailVerified() { return emailVerified; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public String getRecoveryEmailStatus() { return recoveryEmailStatus; }
    public String getPendingEmail() { return pendingEmail; }
    public Instant getPendingEmailExpiresAt() { return pendingEmailExpiresAt; }
    public String getRole() { return role; }
    public String getDesignation() { return designation; }
    public String getPhone() { return phone; }
    public String getBio() { return bio; }
    public String getImage() { return image; }
    public boolean isContactApp() { return contactApp; }
    public boolean isContactWhatsapp() { return contactWhatsapp; }
    public boolean isSecurityWhatsapp() { return securityWhatsapp; }
    public Instant getPasswordChangedAt() { return passwordChangedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastLoginAt() { return lastLoginAt; }
}