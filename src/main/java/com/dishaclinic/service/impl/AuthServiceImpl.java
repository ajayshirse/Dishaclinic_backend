package com.dishaclinic.service.impl;

import com.dishaclinic.dto.request.AuthRequest;
import com.dishaclinic.dto.response.AuthResponse;
import com.dishaclinic.entity.Admin;
import com.dishaclinic.repository.AdminRepository;
import com.dishaclinic.service.AuthService;
import com.dishaclinic.service.ProfileService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@Service
public class AuthServiceImpl implements AuthService {

    private static final String LOGIN_NUMBER_HINT = "Login Number must be 4 to 12 digits and cannot start with 0.";
    private static final String OTP_WRONG = "The OTP is wrong or has expired. Please request a new one.";

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ProfileService activity;   // also writes the profile history (sign-ins, password changes)

    /** Sends the forgot-password OTP in the background so the response time does not reveal whether a Login Number exists. */
    private Executor mailExecutor = Executors.newVirtualThreadPerTaskExecutor();

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

    /** A BCrypt hash used only to spend the same time when the Login Number does not exist (so response time does not reveal it). */
    private volatile String timingHash;

    // ---------------------------------------------------------------- register / login

    @Override
    public AuthResponse register(AuthRequest r) {
        String name = r.getFullName() == null ? "" : r.getFullName().trim();
        Long loginNumber = AuthService.parseLoginNumber(r.getLoginNumber());
        String rawEmail = r.getEmail() == null ? "" : r.getEmail().trim();
        String password = r.getPassword() == null ? "" : r.getPassword();

        if (name.length() < 2 || name.length() > 80) throw bad("Full name must be 2 to 80 characters.");
        if (loginNumber == null) throw bad(LOGIN_NUMBER_HINT);
        String email = null;                                        // the recovery e-mail is optional and starts unverified
        if (!rawEmail.isEmpty()) {
            email = AuthService.normalizeEmail(rawEmail);
            if (email == null) throw bad("Enter a valid email address.");
        }
        checkPassword(password, r.getConfirmPassword());
        if (adminRepository.existsByLoginNumber(loginNumber)) throw conflict("This Login Number is already in use.");
        if (email != null && adminRepository.existsByEmailIgnoreCase(email)) throw conflict("An account with this email already exists.");

        Admin admin = new Admin();
        admin.setFullName(name);
        admin.setLoginNumber(loginNumber);
        admin.setEmail(email);
        admin.setEmailVerified(false);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setRole(adminRepository.count() == 0 ? "SUPER_ADMIN" : "ADMIN");   // the first account becomes the owner
        try {
            return new AuthResponse(adminRepository.save(admin));
        } catch (DataIntegrityViolationException e) {                // someone took the number between the check and the save
            throw conflict("This Login Number or email is already in use.");
        }
    }

    @Override
    public AuthResponse login(AuthRequest r) {
        String rawNumber = r.getLoginNumber() == null ? "" : r.getLoginNumber().trim();
        String password = r.getPassword() == null ? "" : r.getPassword();
        if (rawNumber.isEmpty() || password.isEmpty()) throw bad("Enter your Login Number and password.");
        Long loginNumber = AuthService.parseLoginNumber(rawNumber);
        if (loginNumber == null) throw bad(LOGIN_NUMBER_HINT);

        Admin admin = adminRepository.findByLoginNumber(loginNumber).orElse(null);
        boolean ok = false;
        if (admin == null) {
            equalizeTiming();
        } else {
            ok = admin.isActive()
                    && password.getBytes(StandardCharsets.UTF_8).length <= 72
                    && passwordEncoder.matches(password, admin.getPasswordHash());
        }
        if (!ok) {
            if (admin != null) activity.record(admin.getId(), "Sign-in attempt failed (wrong password)", "Sign-in", "Failed");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Login Number or password.");
        }

        admin.setLastLoginAt(Instant.now());
        AuthResponse out = new AuthResponse(adminRepository.save(admin));
        activity.record(admin.getId(), "Signed in to the admin panel", "Sign-in", "Success");
        return out;
    }

    @Override
    public AuthResponse me(Long adminId) {
        Admin admin = adminRepository.findById(adminId).orElse(null);
        if (admin == null || !admin.isActive()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in to continue.");
        return new AuthResponse(admin);
    }

    // ---------------------------------------------------------------- forgot / reset password

    @Override
    public void forgotPassword(AuthRequest r) {
        // The admin is found by the verified recovery e-mail (the Login Number is still accepted when no e-mail is sent).
        String email = r.getEmail() == null ? "" : r.getEmail().trim();
        Admin admin;
        if (!email.isEmpty()) {
            if (email.length() > 254 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw bad("Enter a valid email address.");
            // From here on the answer is always the same, whether or not the e-mail exists or can receive an OTP.
            admin = adminRepository.findByEmailIgnoreCase(email).orElse(null);
        } else {
            String rawNumber = r.getLoginNumber() == null ? "" : r.getLoginNumber().trim();
            if (rawNumber.isEmpty()) throw bad("Enter your recovery email address.");
            Long loginNumber = AuthService.parseLoginNumber(rawNumber);
            if (loginNumber == null) throw bad(LOGIN_NUMBER_HINT);
            admin = adminRepository.findByLoginNumber(loginNumber).orElse(null);
        }
        if (admin == null || !admin.isActive()) {
            equalizeTiming();
            return;
        }
        if (!admin.isEmailVerified()) {
            equalizeTiming();
            log.info("Password reset asked for admin id {} but there is no verified recovery e-mail, so no OTP was sent.", admin.getId());
            activity.record(admin.getId(), "Password reset requested, but no verified recovery email is set", "Security", "Failed");
            return;
        }
        if (AuthService.secondsUntilResend(admin.getResetOtpSentAt()) > 0) {   // an OTP was sent a moment ago: do not mail-bomb the inbox
            equalizeTiming();
            return;
        }

        String otp = AuthService.generateOtp();
        Instant now = Instant.now();
        admin.setResetOtpHash(passwordEncoder.encode(otp));                  // only the hash is stored
        admin.setResetOtpExpiresAt(now.plusSeconds(AuthService.OTP_EXPIRY_SECONDS));
        admin.setResetOtpAttempts(0);
        admin.setResetOtpSentAt(now);
        adminRepository.save(admin);
        activity.record(admin.getId(), "Password reset OTP sent to " + AuthService.maskEmail(admin.getEmail()), "Security", "Pending");
        final String to = admin.getEmail();
        mailExecutor.execute(() -> {
            try {
                activity.sendOtpEmail(to, "Your DISHA CMS password reset OTP",
                        "Your DISHA CMS password reset OTP is " + otp + ".\n\nIt is valid for 10 minutes and can be used only once.\n"
                                + "If you did not ask to reset your password, ignore this email. Your password has not been changed.", otp);
            } catch (Exception e) {
                log.error("Password reset OTP e-mail could not be sent: {}", e.getMessage());
            }
        });
    }

    /**
     * The row is locked (SELECT ... FOR UPDATE) for the whole check, so two requests with the same OTP cannot both succeed.
     * A wrong OTP must still be counted, so ResponseStatusException does not roll the transaction back.
     */
    @Override
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void resetPassword(AuthRequest r) {
        String email = r.getEmail() == null ? "" : r.getEmail().trim();
        Long loginNumber = email.isEmpty() ? AuthService.parseLoginNumber(r.getLoginNumber())
                : adminRepository.findByEmailIgnoreCase(email).map(Admin::getLoginNumber).orElse(null);
        String otp = r.getOtp() == null ? "" : r.getOtp().trim();
        String password = r.getPassword() == null ? "" : r.getPassword();
        if (loginNumber == null && email.isEmpty()) throw bad(LOGIN_NUMBER_HINT);
        if (!AuthService.isOtpFormat(otp)) throw bad("Enter the 6-digit OTP.");
        checkPassword(password, r.getConfirmPassword());          // a weak password does not use up an OTP attempt

        Admin admin = loginNumber == null ? null : adminRepository.lockByLoginNumber(loginNumber).orElse(null);
        if (admin == null) {
            equalizeTiming();
            throw bad(OTP_WRONG);
        }
        if (!admin.isActive() || admin.getResetOtpHash() == null || admin.getResetOtpExpiresAt() == null
                || AuthService.isOtpExpired(admin.getResetOtpExpiresAt()) || admin.getResetOtpAttempts() >= AuthService.OTP_MAX_ATTEMPTS)
            throw bad(OTP_WRONG);

        if (!passwordEncoder.matches(otp, admin.getResetOtpHash())) {
            int attempts = admin.getResetOtpAttempts() + 1;
            admin.setResetOtpAttempts(attempts);
            if (attempts >= AuthService.OTP_MAX_ATTEMPTS) clearResetOtp(admin);   // the 5th wrong try kills the OTP
            adminRepository.save(admin);
            activity.record(admin.getId(), "Password reset OTP entered incorrectly", "Security", "Failed");
            throw bad(OTP_WRONG);
        }

        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setPasswordChangedAt(Instant.now());
        admin.bumpTokenVersion();                                  // signs out every device (access AND refresh tokens)
        clearResetOtp(admin);                                      // an OTP works only once
        adminRepository.save(admin);
        activity.record(admin.getId(), "Password reset with an e-mail OTP", "Security", "Success");
    }

    @Override
    public int tokenVersion(Long adminId) {
        return adminRepository.findById(adminId).map(Admin::getTokenVersion).orElse(0);
    }

    @Override
    public AuthResponse changePassword(Long adminId, AuthRequest r) {
        Admin admin = adminRepository.findById(adminId).orElse(null);
        if (admin == null || !admin.isActive()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in to continue.");
        String cur = r.getCurrentPassword() == null ? "" : r.getCurrentPassword();
        String nw = r.getPassword() == null ? "" : r.getPassword();

        if (cur.isEmpty()) throw bad("Enter your current password.");
        if (cur.getBytes(StandardCharsets.UTF_8).length > 72 || !passwordEncoder.matches(cur, admin.getPasswordHash())) {
            activity.record(adminId, "Password change rejected (current password incorrect)", "Security", "Failed");
            throw bad("Current password is incorrect.");
        }
        checkPassword(nw, r.getConfirmPassword());
        if (nw.equals(cur)) throw bad("The new password must be different from the current one.");

        admin.setPasswordHash(passwordEncoder.encode(nw));
        admin.setPasswordChangedAt(Instant.now());
        admin.bumpTokenVersion();                                  // every other device is signed out
        adminRepository.save(admin);
        activity.record(adminId, "Password changed", "Security", "Success");
        return new AuthResponse(admin);
    }

    // ---------------------------------------------------------------- helpers

    private static void clearResetOtp(Admin admin) {
        admin.setResetOtpHash(null);
        admin.setResetOtpExpiresAt(null);
        admin.setResetOtpAttempts(0);
        admin.setResetOtpSentAt(null);
    }

    /** Does one BCrypt hash, so "no such Login Number" takes about as long as a real check. */
    private void equalizeTiming() {
        String h = timingHash;
        if (h == null) {
            h = passwordEncoder.encode("timing-equalizer-not-a-real-password");
            timingHash = h;
        }
        passwordEncoder.matches("timing-equalizer-wrong-guess", h);
    }

    private static void checkPassword(String password, String confirm) {
        if (password.length() < 8) throw bad("Password must be at least 8 characters.");
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) throw bad("Password must be at most 72 characters.");
        if (!password.chars().anyMatch(Character::isLetter) || !password.chars().anyMatch(Character::isDigit))
            throw bad("Password must include at least one letter and one number.");
        if (!password.equals(confirm)) throw bad("Passwords do not match.");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}