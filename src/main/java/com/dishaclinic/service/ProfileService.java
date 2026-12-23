package com.dishaclinic.service;

import com.dishaclinic.dto.request.ProfileRequest;
import com.dishaclinic.dto.response.ProfileResponse;
import com.dishaclinic.entity.ProfileActivity;

import java.util.List;

public interface ProfileService {

    ProfileResponse get(Long adminId);

    /** Saves name, designation, phone and bio. The Login Number is read-only and the recovery email changes only through the OTP methods below. */
    ProfileResponse update(Long adminId, ProfileRequest request);

    /** Takes the photo as a byte[], saves it in the admins table (image_data, LONGBLOB) and stores its URL (/api/profile/photo/{key}) in admins.image. Replaces the old photo. */
    ProfileResponse savePhoto(Long adminId, byte[] image);

    ProfileResponse removePhoto(Long adminId);

    /** The admin whose photo URL ends with this key (the bytes are in getImageData()), or null. */
    com.dishaclinic.entity.Admin findPhoto(String photoKey);

    /** Saves the three notification switches. */
    ProfileResponse updateNotifications(Long adminId, ProfileRequest request);

    /** Newest first. category null = everything. */
    List<ProfileActivity> activity(Long adminId, String category, int limit);

    /** Removes the profile/notification history. Sign-in and Security rows stay as an audit trail. */
    int clearActivity(Long adminId);

    /** Adds or changes the recovery email: mails a 6-digit OTP to the NEW address. The address is saved as the recovery email only after verifyRecoveryEmail succeeds. */
    ProfileResponse sendRecoveryEmailOtp(Long adminId, String email);

    /** Checks the OTP (hashed, 10 minutes, 5 attempts, once only). On success the pending address becomes the verified recovery email. */
    ProfileResponse verifyRecoveryEmail(Long adminId, String otp);

    /** Drops a recovery email change that is waiting for its OTP. The saved recovery email is not touched. */
    ProfileResponse cancelRecoveryEmailChange(Long adminId);

    /** Sends an OTP e-mail through the SMTP settings in .env (spring.mail.*). Throws ResponseStatusException 503 when it cannot be sent. */
    void sendOtpEmail(String toEmail, String subject, String text, String otp);

    /** Adds one line to the admin's history (device and IP come from the current request). Never throws. */
    void record(Long adminId, String description, String category, String status);
}