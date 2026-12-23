package com.dishaclinic.service.impl;

import com.dishaclinic.dto.request.ProfileRequest;
import com.dishaclinic.entity.ProfileActivity;
import com.dishaclinic.dto.response.ProfileResponse;
import com.dishaclinic.entity.Admin;
import com.dishaclinic.repository.ProfileActivityRepository;
import com.dishaclinic.repository.AdminRepository;
import com.dishaclinic.service.AuthService;
import com.dishaclinic.service.ProfileService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ProfileServiceImpl implements ProfileService {

    private static final Pattern PHONE = Pattern.compile("^\\+?\\d{10,14}$");
    private static final String PHOTO_URL = "/uploads/profile/";            // photos saved in the uploads folder by an older version
    private static final String PHOTO_API_URL = "/api/profile/photo/";     // photos kept in the database
    private static final long MAX_PHOTO_BYTES = 1024L * 1024;   // 1 MB: the photo is a column of the admin row, which is read on every request

    /** Folder for uploaded files. Relative paths are relative to where the backend is started. Override with UPLOAD_DIR / app.upload-dir. */
    @Value("${app.upload-dir:uploads}")
    private String uploadDir;

    @Autowired
    private AdminRepository admins;

    @Autowired
    private ProfileActivityRepository activities;

    @Autowired
    private PasswordEncoder passwordEncoder;   // the OTP is stored as a BCrypt hash, like a password

    /** Only exists when spring.mail.host is set in .env (same SMTP settings the project already used). */
    @Autowired(required = false)
    private JavaMailSender mailSender;

    @Value("${spring.mail.host:}")
    private String mailHost;

    @Value("${spring.mail.username:}")
    private String mailFrom;

    /** LOCAL TESTING ONLY: when e-mail is not configured, write the OTP in the log instead of failing. Keep false in production. */
    @Value("${app.mail.dev-log-otp:false}")
    private boolean devLogOtp;

    private static final Logger log = LoggerFactory.getLogger(ProfileServiceImpl.class);

    @Override
    public ProfileResponse get(Long adminId) {
        return new ProfileResponse(load(adminId));
    }

    @Override
    public ProfileResponse update(Long adminId, ProfileRequest r) {
        Admin a = load(adminId);
        String sentLogin = clean(r.getLoginNumber());
        if (!sentLogin.isEmpty() && !sentLogin.equals(String.valueOf(a.getLoginNumber()))) throw bad("Login Number cannot be changed.");
        String sentEmail = clean(r.getEmail());
        if (!sentEmail.isEmpty() && (a.getEmail() == null || !sentEmail.equalsIgnoreCase(a.getEmail())))
            throw bad("To add or change your recovery email, request an OTP (POST /api/profile/recovery-email/send-otp) and verify it. It is saved only after verification.");
        String name = clean(r.getName());
        String designation = clean(r.getDesignation());
        String phone = clean(r.getPhone()).replaceAll("[\\s\\-()]", "");
        String bio = clean(r.getBio());

        if (name.length() < 2 || name.length() > 80) throw bad("Full name must be 2 to 80 characters.");
        if (designation.length() > 80) throw bad("Designation can be at most 80 characters.");
        if (!phone.isEmpty() && !PHONE.matcher(phone).matches()) throw bad("Enter a valid mobile number (10 to 14 digits, optional + country code).");
        if (bio.length() > 300) throw bad("Bio can be at most 300 characters.");

        a.setFullName(name);
        a.setDesignation(designation.isEmpty() ? null : designation);
        a.setPhone(phone.isEmpty() ? null : phone);
        a.setBio(bio.isEmpty() ? null : bio);
        admins.save(a);

        record(adminId, "Updated profile details", "Account", "Success");
        return new ProfileResponse(a);
    }

    @Override
    public ProfileResponse savePhoto(Long adminId, byte[] data) {
        Admin a = load(adminId);
        if (data == null || data.length == 0) throw bad("Choose a photo to upload.");
        if (data.length > MAX_PHOTO_BYTES) throw bad("The photo is larger than 1 MB.");
        String ext = imageType(data);   // decided from the file's own bytes, not from the name the browser sent
        if (ext == null) throw bad("Use a JPG, PNG, WebP or GIF photo.");

        // the image bytes are saved in the admin row (LONGBLOB) and only the URL goes in `image`
        deletePhotoFile(a.getImage());   // an old file in the uploads folder (from an older version) is cleaned up
        a.setImageData(data);
        a.setImageType(mime(ext));
        a.setImage(PHOTO_API_URL + UUID.randomUUID());
        admins.save(a);
        record(adminId, "Profile photo changed", "Account", "Success");
        return new ProfileResponse(a);
    }

    @Override
    public ProfileResponse removePhoto(Long adminId) {
        Admin a = load(adminId);
        if (a.getImage() != null) {
            deletePhotoFile(a.getImage());
            a.setImage(null);
            a.setImageData(null);
            a.setImageType(null);
            admins.save(a);
            record(adminId, "Profile photo removed", "Account", "Success");
        }
        return new ProfileResponse(a);
    }

    @Override
    public Admin findPhoto(String photoKey) {
        if (photoKey == null || photoKey.isBlank()) return null;
        return admins.findByImage(PHOTO_API_URL + photoKey).filter(x -> x.getImageData() != null).orElse(null);
    }

    private static String mime(String ext) {
        return switch (ext) {
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            default -> "image/jpeg";
        };
    }

    private Path photoDir() {
        return Path.of(uploadDir, "profile").toAbsolutePath().normalize();
    }

    /** Deletes the old photo file. Only files inside the profile folder are ever touched, and a failure is not an error. */
    private void deletePhotoFile(String url) {
        if (url == null || !url.startsWith(PHOTO_URL)) return;   // empty, or an old base64 value: no file to delete
        try {
            Path file = Path.of(url.substring(PHOTO_URL.length())).getFileName();
            if (file != null) Files.deleteIfExists(photoDir().resolve(file.toString()));
        } catch (Exception e) {
            log.warn("Could not delete the old profile photo: {}", e.getMessage());
        }
    }

    /** "jpg", "png", "gif" or "webp" when the bytes really are that image type, otherwise null. */
    private static String imageType(byte[] d) {
        if (d.length < 12) return null;
        if ((d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "jpg";
        if ((d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "png";
        if (d[0] == 'G' && d[1] == 'I' && d[2] == 'F' && d[3] == '8') return "gif";
        if (d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F' && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') return "webp";
        return null;
    }

    // ---------------------------------------------------------------- recovery email (add / change / verify)

    @Override
    public ProfileResponse sendRecoveryEmailOtp(Long adminId, String rawEmail) {
        Admin a = load(adminId);
        String email = AuthService.normalizeEmail(rawEmail);
        if (email == null) throw bad("Enter a valid email address.");
        if (a.isEmailVerified() && email.equalsIgnoreCase(a.getEmail())) throw bad("This is already your verified recovery email.");

        Admin owner = admins.findByEmailIgnoreCase(email).orElse(null);
        if (owner != null && !owner.getId().equals(adminId))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This email address is already used by another admin account.");

        long wait = AuthService.secondsUntilResend(a.getEmailOtpSentAt());
        if (wait > 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Please wait " + wait + " seconds before requesting another OTP.");

        String otp = AuthService.generateOtp();
        Instant now = Instant.now();
        a.setPendingEmail(email);                                   // `email` (the saved recovery email) is NOT touched yet
        a.setEmailOtpHash(passwordEncoder.encode(otp));
        a.setEmailOtpExpiresAt(now.plusSeconds(AuthService.OTP_EXPIRY_SECONDS));
        a.setEmailOtpAttempts(0);
        a.setEmailOtpSentAt(now);
        admins.save(a);

        try {
            sendOtpEmail(email, "Verify your DISHA CMS recovery email",
                    "Your DISHA CMS recovery email verification OTP is " + otp + ".\n\nIt is valid for 10 minutes and can be used only once.\n"
                            + "If you did not ask for this, ignore this email. Nothing has been changed.", otp);
        } catch (ResponseStatusException e) {
            clearPendingEmail(a);                                   // nothing was delivered, so there is nothing to verify
            admins.save(a);
            record(adminId, "Recovery email OTP could not be sent to " + AuthService.maskEmail(email), "Security", "Failed");
            throw e;
        }
        record(adminId, "Recovery email OTP sent to " + AuthService.maskEmail(email), "Security", "Pending");
        return new ProfileResponse(a);
    }

    /**
     * The admin row is locked (SELECT ... FOR UPDATE) so an OTP can be used only once. A wrong OTP must still be counted,
     * so ResponseStatusException does not roll the transaction back.
     */
    @Override
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public ProfileResponse verifyRecoveryEmail(Long adminId, String rawOtp) {
        Admin a = admins.lockById(adminId).filter(Admin::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in to continue."));
        String otp = rawOtp == null ? "" : rawOtp.trim();
        if (!AuthService.isOtpFormat(otp)) throw bad("Enter the 6-digit OTP.");

        String wrong = "The OTP is wrong or has expired. Please request a new one.";
        if (a.getPendingEmail() == null || a.getEmailOtpHash() == null || a.getEmailOtpExpiresAt() == null)
            throw bad("No recovery email is waiting for verification. Please request an OTP first.");
        if (AuthService.isOtpExpired(a.getEmailOtpExpiresAt()) || a.getEmailOtpAttempts() >= AuthService.OTP_MAX_ATTEMPTS) {
            clearPendingEmail(a);
            admins.save(a);
            throw bad(wrong);
        }

        if (!passwordEncoder.matches(otp, a.getEmailOtpHash())) {
            int attempts = a.getEmailOtpAttempts() + 1;
            a.setEmailOtpAttempts(attempts);
            boolean dead = attempts >= AuthService.OTP_MAX_ATTEMPTS;
            if (dead) clearPendingEmail(a);                         // the 5th wrong try kills the OTP
            admins.save(a);
            record(adminId, "Recovery email OTP entered incorrectly", "Security", "Failed");
            throw bad(dead ? "Too many wrong attempts. Please request a new OTP."
                    : wrong + " " + (AuthService.OTP_MAX_ATTEMPTS - attempts) + " attempt(s) left.");
        }

        String verified = a.getPendingEmail();
        Admin owner = admins.findByEmailIgnoreCase(verified).orElse(null);
        if (owner != null && !owner.getId().equals(adminId)) {      // another admin verified this address while this OTP was pending
            clearPendingEmail(a);
            admins.save(a);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This email address is already used by another admin account.");
        }

        a.setEmail(verified);                                       // saved only now, after a successful verification
        a.setEmailVerified(true);
        a.setEmailVerifiedAt(Instant.now());
        clearPendingEmail(a);
        a.setResetOtpHash(null);                                    // a password-reset OTP mailed to the OLD address must not work any more
        a.setResetOtpExpiresAt(null);
        a.setResetOtpAttempts(0);
        a.setResetOtpSentAt(null);
        admins.saveAndFlush(a);
        record(adminId, "Recovery email verified and saved (" + AuthService.maskEmail(verified) + ")", "Security", "Success");
        return new ProfileResponse(a);
    }

    @Override
    public ProfileResponse cancelRecoveryEmailChange(Long adminId) {
        Admin a = load(adminId);
        if (a.getPendingEmail() != null) {
            clearPendingEmail(a);
            admins.save(a);
            record(adminId, "Recovery email change cancelled", "Security", "Success");
        }
        return new ProfileResponse(a);
    }

    @Override
    public void sendOtpEmail(String to, String subject, String text, String otp) {
        if (mailSender == null || mailHost == null || mailHost.isBlank()) {
            if (devLogOtp) {
                log.warn("[DEV ONLY] E-mail is not configured. OTP for {}: {}", AuthService.maskEmail(to), otp);
                return;
            }
            log.error("E-mail is not configured (set spring.mail.host, username and password in .env). No OTP was sent.");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The email service is not configured.");
        }
        try {
            SimpleMailMessage mail = new SimpleMailMessage();
            if (mailFrom != null && !mailFrom.isBlank()) mail.setFrom(mailFrom);
            mail.setTo(to);
            mail.setSubject(subject);
            mail.setText(text);
            mailSender.send(mail);
        } catch (Exception e) {
            log.error("Could not send an OTP e-mail to {}: {}", AuthService.maskEmail(to), e.getMessage());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The email could not be sent. Please try again later.");
        }
    }

    private static void clearPendingEmail(Admin a) {
        a.setPendingEmail(null);
        a.setEmailOtpHash(null);
        a.setEmailOtpExpiresAt(null);
        a.setEmailOtpAttempts(0);
        a.setEmailOtpSentAt(null);
    }

    @Override
    public ProfileResponse updateNotifications(Long adminId, ProfileRequest r) {
        Admin a = load(adminId);
        a.setNotifContactApp(r.isContactApp());
        a.setNotifContactWhatsapp(r.isContactWhatsapp());
        a.setNotifSecurityWhatsapp(r.isSecurityWhatsapp());
        admins.save(a);
        record(adminId, "Notification preferences updated", "Notifications", "Success");
        return new ProfileResponse(a);
    }

    @Override
    public List<ProfileActivity> activity(Long adminId, String category, int limit) {
        PageRequest page = PageRequest.of(0, Math.max(1, Math.min(limit, 200)));
        List<ProfileActivity> rows = category == null || category.isBlank()
                ? activities.findByAdminIdOrderByCreatedAtDescIdDesc(adminId, page)
                : activities.findByAdminIdAndCategoryOrderByCreatedAtDescIdDesc(adminId, category, page);
        return rows;
    }

    @Override
    public int clearActivity(Long adminId) {
        return activities.deleteByAdminIdExceptCategories(adminId, List.of("Sign-in", "Security"));
    }

    @Override
    public void record(Long adminId, String description, String category, String status) {
        if (adminId == null) return;
        try {
            ProfileActivity a = new ProfileActivity();
            a.setAdminId(adminId);
            a.setDescription(description);
            a.setCategory(category);
            a.setStatus(status);
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes sra) {
                HttpServletRequest req = sra.getRequest();
                a.setDevice(device(req.getHeader("User-Agent")));
                a.setIpAddress(req.getRemoteAddr());   // not X-Forwarded-For: that header can be faked by the client
            }
            activities.save(a);
        } catch (Exception e) {
            log.warn("Could not write profile activity: {}", e.getMessage());
        }
    }

    /** "Chrome on Windows" from the User-Agent header. */
    private static String device(String ua) {
        if (ua == null) return "Unknown device";
        String browser = ua.contains("Edg/") ? "Edge" : ua.contains("OPR/") ? "Opera" : ua.contains("Firefox/") ? "Firefox"
                : ua.contains("Chrome/") ? "Chrome" : ua.contains("Safari/") ? "Safari" : "Browser";
        String os = ua.contains("Windows") ? "Windows" : ua.contains("Android") ? "Android"
                : (ua.contains("iPhone") || ua.contains("iPad")) ? "iOS" : ua.contains("Mac OS X") ? "macOS"
                : ua.contains("Linux") ? "Linux" : "Unknown OS";
        return browser + " on " + os;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private Admin load(Long adminId) {
        return admins.findById(adminId).filter(Admin::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in to continue."));
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }
}