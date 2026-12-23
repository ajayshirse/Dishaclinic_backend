package com.dishaclinic.dto.request;

/**
 * One request body for login, forgot-password, reset-password, change-password and register.
 * Login: loginNumber, password, rememberMe. Forgot password: loginNumber. Reset password: loginNumber, otp, password, confirmPassword.
 */
public class AuthRequest {

    private String fullName;
    /** The unique numeric Login Number (4 to 12 digits, no leading zero). Send it as a JSON string, e.g. "100001". */
    private String loginNumber;
    /** Only used by register (the optional recovery e-mail). Sign-in no longer uses it. */
    private String email;
    private String password;
    private String confirmPassword;
    private Boolean rememberMe;
    /** Only used by reset-password: the 6-digit OTP from the e-mail. */
    private String otp;
    /** Only used by change-password (the new password goes in `password`). */
    private String currentPassword;

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getLoginNumber() { return loginNumber; }
    public void setLoginNumber(String loginNumber) { this.loginNumber = loginNumber; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
    public String getOtp() { return otp; }
    public void setOtp(String otp) { this.otp = otp; }
    public Boolean getRememberMe() { return rememberMe; }
    public void setRememberMe(Boolean rememberMe) { this.rememberMe = rememberMe; }
    public String getCurrentPassword() { return currentPassword; }
    public void setCurrentPassword(String currentPassword) { this.currentPassword = currentPassword; }
}