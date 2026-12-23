package com.dishaclinic.dto.request;

/**
 * One request body for My Profile: the profile form (name, designation, phone, bio) and the notification switches.
 * `loginNumber` and `email` are accepted only so a client may send back the whole profile object: they must equal the saved values,
 * because the Login Number is read-only and the recovery email changes only through the OTP endpoints.
 */
public class ProfileRequest {

    private String name;
    private String loginNumber;
    private String email;
    /** Only used by POST /api/profile/recovery-email/verify-otp. */
    private String otp;
    private String designation;
    private String phone;
    private String bio;
    private boolean contactApp;
    private boolean contactWhatsapp;
    private boolean securityWhatsapp;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLoginNumber() { return loginNumber; }
    public void setLoginNumber(String loginNumber) { this.loginNumber = loginNumber; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getOtp() { return otp; }
    public void setOtp(String otp) { this.otp = otp; }
    public String getDesignation() { return designation; }
    public void setDesignation(String designation) { this.designation = designation; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public boolean isContactApp() { return contactApp; }
    public void setContactApp(boolean contactApp) { this.contactApp = contactApp; }
    public boolean isContactWhatsapp() { return contactWhatsapp; }
    public void setContactWhatsapp(boolean contactWhatsapp) { this.contactWhatsapp = contactWhatsapp; }
    public boolean isSecurityWhatsapp() { return securityWhatsapp; }
    public void setSecurityWhatsapp(boolean securityWhatsapp) { this.securityWhatsapp = securityWhatsapp; }
}