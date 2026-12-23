package com.dishaclinic.dto.response;

import com.dishaclinic.entity.Admin;

/** One response body for login, register and me. Never contains the password hash. */
public class AuthResponse {

    private Long id;
    private String loginNumber;
    private String fullName;
    /** The recovery e-mail (kept under the old name `email` so existing clients keep working). */
    private String email;
    private boolean emailVerified;
    private String role;
    private String phone;
    private String designation;
    private String bio;
    private String image;

    public AuthResponse() { }

    public AuthResponse(Admin a) {
        this.id = a.getId();
        this.loginNumber = a.getLoginNumber() == null ? null : String.valueOf(a.getLoginNumber());
        this.fullName = a.getFullName();
        this.email = a.getEmail();
        this.emailVerified = a.isEmailVerified();
        this.role = a.getRole();
        this.phone = a.getPhone();
        this.designation = a.getDesignation();
        this.bio = a.getBio();
        this.image = a.getImage();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getLoginNumber() { return loginNumber; }
    public void setLoginNumber(String loginNumber) { this.loginNumber = loginNumber; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public boolean isEmailVerified() { return emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getPhone() { return phone; }
    public String getDesignation() { return designation; }
    public String getBio() { return bio; }
    public String getImage() { return image; }
}