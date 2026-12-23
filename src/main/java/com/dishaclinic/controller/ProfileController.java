package com.dishaclinic.controller;

import com.dishaclinic.dto.request.ProfileRequest;
import com.dishaclinic.entity.ProfileActivity;
import com.dishaclinic.dto.response.ProfileResponse;
import com.dishaclinic.service.ProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** My Profile. Every call is about the signed-in admin only; the id comes from the login cookie, never from the request. */
@RestController
@RequestMapping("/api/profile")
public class ProfileController {

    @Autowired
    private ProfileService profileService;

    @Autowired
    private com.dishaclinic.repository.AdminRepository admins;

    /** Panel preferences and theme of the signed-in admin (JSON text). */
    @GetMapping(value = "/ui-settings", produces = MediaType.APPLICATION_JSON_VALUE)
    public String uiSettings(Authentication auth) {
        String json = admins.findById(id(auth)).orElseThrow().getUiSettings();
        return json == null ? "{}" : json;
    }

    @PutMapping("/ui-settings")
    public void saveUiSettings(Authentication auth, @RequestBody String json) {
        if (json.length() > 20_000) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "Too large");
        var admin = admins.findById(id(auth)).orElseThrow();
        admin.setUiSettings(json);
        admins.save(admin);
    }

    @GetMapping
    public ProfileResponse get(Authentication auth) {
        return profileService.get(id(auth));
    }

    @PutMapping
    public ProfileResponse update(Authentication auth, @RequestBody ProfileRequest request) {
        return profileService.update(id(auth), request);
    }

    /** Add or change the recovery email: mails an OTP to the NEW address. It is saved only after verify-otp succeeds. */
    @PostMapping("/recovery-email/send-otp")
    public Map<String, Object> sendRecoveryEmailOtp(Authentication auth, @RequestBody ProfileRequest request) {
        ProfileResponse profile = profileService.sendRecoveryEmailOtp(id(auth), request.getEmail());
        return Map.of("message", "A 6-digit OTP has been sent to the new email address. It is valid for 10 minutes.", "profile", profile);
    }

    @PostMapping("/recovery-email/verify-otp")
    public Map<String, Object> verifyRecoveryEmail(Authentication auth, @RequestBody ProfileRequest request) {
        ProfileResponse profile = profileService.verifyRecoveryEmail(id(auth), request.getOtp());
        return Map.of("message", "Recovery email verified and saved.", "profile", profile);
    }

    /** Drops a recovery email change that is waiting for its OTP. */
    @DeleteMapping("/recovery-email/pending")
    public Map<String, Object> cancelRecoveryEmailChange(Authentication auth) {
        return Map.of("message", "Pending recovery email change cancelled.", "profile", profileService.cancelRecoveryEmailChange(id(auth)));
    }

    /**
     * The photo is sent as form-data (multipart) in the part named "file" and read as a byte[].
     * The image is kept in the admins table (image_data, LONGBLOB), nothing is written to the uploads folder. The `image` column and the
     * `image` field of the response hold ONLY the photo's URL (e.g. /api/profile/photo/3f2a...). No base64 anywhere.
     */
    @PostMapping(value = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProfileResponse uploadPhoto(Authentication auth, @RequestPart("file") byte[] file) {
        return profileService.savePhoto(id(auth), file);
    }

    /** Public on purpose (an <img> tag cannot refresh a login); the key in the URL is random and changes with every new photo. */
    @GetMapping("/photo/{key}")
    public ResponseEntity<byte[]> photo(@PathVariable String key) {
        com.dishaclinic.entity.Admin a = profileService.findPhoto(key);
        if (a == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(a.getImageType() == null ? "image/jpeg" : a.getImageType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(a.getImageData());
    }

    @DeleteMapping("/photo")
    public ProfileResponse removePhoto(Authentication auth) {
        return profileService.removePhoto(id(auth));
    }

    @PutMapping("/notifications")
    public ProfileResponse notifications(Authentication auth, @RequestBody ProfileRequest request) {
        return profileService.updateNotifications(id(auth), request);
    }

    @GetMapping("/activity")
    public List<ProfileActivity> activity(Authentication auth, @RequestParam(required = false) String category,
                                          @RequestParam(defaultValue = "200") int limit) {
        return profileService.activity(id(auth), category, limit);
    }

    @DeleteMapping("/activity")
    public Map<String, Object> clearActivity(Authentication auth) {
        return Map.of("removed", profileService.clearActivity(id(auth)));
    }

    private static Long id(Authentication auth) {
        return (Long) auth.getPrincipal();
    }

    /** A unique value (recovery email) was taken between the check and the save. Applies to this controller only. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> duplicateValue(DataIntegrityViolationException e) {
        String cause = String.valueOf(e.getMostSpecificCause().getMessage()).toLowerCase();
        boolean duplicate = cause.contains("duplicate") || cause.contains("unique");
        HttpStatus status = duplicate ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(Map.of("status", status.value(), "error", status.getReasonPhrase(),
                "message", duplicate ? "This email address is already in use." : "The data could not be saved because a value is not valid."));
    }
}