package com.dishaclinic.service;

import com.dishaclinic.dto.request.AuthRequest;
import com.dishaclinic.dto.response.AuthResponse;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;

public interface AuthService {

    // ---- OTP rules shared by "forgot password" and "verify recovery email"
    long OTP_EXPIRY_SECONDS = 10L * 60L;
    int OTP_MAX_ATTEMPTS = 5;
    long OTP_RESEND_COOLDOWN_SECONDS = 60L;

    /** The Login Number as a Long, or null when it is not 4 to 12 digits (no leading zero). */
    static Long parseLoginNumber(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        return s.matches("[1-9][0-9]{3,11}") ? Long.valueOf(s) : null;
    }

    /** The e-mail trimmed and in lower case, or null when it is not valid (or longer than 254 characters). */
    static String normalizeEmail(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        return (s.isEmpty() || s.length() > 254 || !s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) ? null : s;
    }

    static boolean isOtpFormat(String raw) {
        return raw != null && raw.matches("[0-9]{6}");
    }

    /** "john@gmail.com" becomes "j***@gmail.com" (safe for the activity history). */
    static String maskEmail(String email) {
        if (email == null || email.isBlank()) return "";
        int at = email.indexOf('@');
        return at < 1 ? "***" : email.charAt(0) + "***" + email.substring(at);
    }

    /** A random 6-digit OTP (SecureRandom), leading zeros kept. A new one is generated on every call. */
    static String generateOtp() {
        return String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1_000_000));
    }

    static boolean isOtpExpired(Instant expiresAt) {
        return expiresAt == null || !expiresAt.isAfter(Instant.now());
    }

    /** Seconds the admin must still wait before another OTP may be sent. 0 means allowed now. */
    static long secondsUntilResend(Instant lastSentAt) {
        if (lastSentAt == null) return 0;
        return Math.max(0, lastSentAt.plusSeconds(OTP_RESEND_COOLDOWN_SECONDS).getEpochSecond() - Instant.now().getEpochSecond());
    }

    /** Creates an admin with a unique Login Number (not exposed as an API endpoint; used for seeding and future user management). */
    AuthResponse register(AuthRequest request);

    /** Signs in with Login Number + password. */
    AuthResponse login(AuthRequest request);

    AuthResponse me(Long adminId);

    /**
     * Takes a Login Number, and mails a 6-digit OTP to that admin's VERIFIED recovery e-mail.
     * Always returns normally for a well-formed Login Number, so nobody can find out which Login Numbers exist.
     */
    void forgotPassword(AuthRequest request);

    /** Checks Login Number + OTP (hashed, 10 minutes, 5 attempts, once only), saves the new password and signs every device out. */
    void resetPassword(AuthRequest request);

    /** The number login tokens must carry to still be valid for this admin. */
    int tokenVersion(Long adminId);

    /** Checks the current password, saves the new one and signs every other device out. Returns the admin. */
    AuthResponse changePassword(Long adminId, AuthRequest request);
}