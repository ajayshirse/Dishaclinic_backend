package com.dishaclinic.controller;

import com.dishaclinic.dto.request.AuthRequest;
import com.dishaclinic.service.ProfileService;
import com.dishaclinic.dto.response.AuthResponse;
import com.dishaclinic.service.AuthService;
import com.dishaclinic.security.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private AuthService authService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ProfileService activity;

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody AuthRequest request) {
        AuthResponse admin = authService.login(request);
        // two HttpOnly cookies: the short-lived access token and the long-lived refresh token
        List<String> cookies = jwtService.loginCookies(admin.getId(), authService.tokenVersion(admin.getId()), Boolean.TRUE.equals(request.getRememberMe()));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookies.toArray(new String[0])).body(Map.of("admin", admin));
    }

    /**
     * Public (it is called when the access token has expired). Needs a valid refresh cookie and gives back a new access cookie.
     * 401 means the refresh token is missing, expired, or was cancelled by a password change - the admin must sign in again.
     */
    @PostMapping("/refresh")
    public ResponseEntity<Map<String, Object>> refresh(@CookieValue(name = JwtService.REFRESH_COOKIE_NAME, required = false) String refreshToken) {
        JwtService.Claims claims = jwtService.refreshClaims(refreshToken);
        if (claims == null || authService.tokenVersion(claims.adminId()) != claims.version())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expired. Please sign in again.");
        AuthResponse admin = authService.me(claims.adminId());   // 401 when the admin was deactivated
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, jwtService.accessCookie(admin.getId(), claims.version())).body(Map.of("admin", admin));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Long adminId) activity.record(adminId, "Signed out", "Sign-in", "Success");
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, jwtService.logoutCookies().toArray(new String[0])).body(Map.of("message", "Signed out."));
    }

    @PostMapping("/forgot-password")
    public Map<String, Object> forgotPassword(@RequestBody AuthRequest request) {
        authService.forgotPassword(request);
        return Map.of("message", "If this email address is a verified recovery email, a 6-digit OTP has been sent to it. It is valid for 10 minutes.");
    }

    @PostMapping("/reset-password")
    public Map<String, Object> resetPassword(@RequestBody AuthRequest request) {
        authService.resetPassword(request);
        return Map.of("message", "Password updated. You can sign in now.");
    }

    /** Needs a login. The device that changed the password gets fresh access + refresh cookies; every other device is signed out. */
    @PostMapping("/change-password")
    public ResponseEntity<Map<String, Object>> changePassword(Authentication authentication,
                                                              @CookieValue(name = JwtService.REFRESH_COOKIE_NAME, required = false) String oldRefreshToken, @RequestBody AuthRequest request) {
        Long adminId = (Long) authentication.getPrincipal();
        AuthResponse admin = authService.changePassword(adminId, request);
        List<String> cookies = jwtService.reissueCookies(oldRefreshToken, adminId, authService.tokenVersion(adminId));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookies.toArray(new String[0]))
                .body(Map.of("message", "Password updated. Other devices were signed out.", "admin", admin));
    }

    /** The signed-in admin. 401 when not signed in. */
    @GetMapping("/me")
    public Map<String, Object> me(Authentication authentication) {
        return Map.of("admin", authService.me((Long) authentication.getPrincipal()));
    }
}