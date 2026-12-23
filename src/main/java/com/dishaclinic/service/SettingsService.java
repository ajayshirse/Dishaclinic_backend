package com.dishaclinic.service;

import com.dishaclinic.dto.request.WebsiteSettingRequest;
import com.dishaclinic.dto.response.WebsiteSettingResponse;
import com.dishaclinic.entity.WebsiteSetting;
import org.springframework.web.multipart.MultipartFile;

public interface SettingsService {

    /** The draft the admin edits. Created from the clinic's default values the first time it is asked for. */
    WebsiteSettingResponse getDraft();

    /** The published copy the public website reads. 404 until "publish" has been called once. */
    WebsiteSettingResponse getPublished();

    /** Updates every section that is present in the request (a missing field is left unchanged). */
    WebsiteSettingResponse updateAll(Long adminId, WebsiteSettingRequest request);

    /**
     * Updates one section: identity | contact | hours | social | navigation | seo (the CMS step ids id | ct | hr | so | nv | sd also work).
     * Only the fields that belong to that section are read from the request.
     */
    WebsiteSettingResponse updateSection(Long adminId, String section, WebsiteSettingRequest request);

    /** Copies the draft to the published row. */
    WebsiteSettingResponse publish(Long adminId);

    /** Throws the draft away and goes back to the published copy. */
    WebsiteSettingResponse discardDraft(Long adminId);

    /** Saves an uploaded image and puts its URL in the draft. field = logo | favicon | ogImage. */
    WebsiteSettingResponse uploadImage(Long adminId, String field, MultipartFile file);

    /** The stored image (bytes + type) for a key from /api/public/website-images/{key}, or null. */
    WebsiteSetting.Image findImage(String key);

    /* ---- social links ---- */
    WebsiteSettingResponse addSocial(Long adminId, WebsiteSettingRequest.SocialItem item);
    WebsiteSettingResponse updateSocial(Long adminId, Long id, WebsiteSettingRequest.SocialItem item);
    WebsiteSettingResponse deleteSocial(Long adminId, Long id);

    /* ---- header "Services" dropdown groups ---- */
    WebsiteSettingResponse addGroup(Long adminId, WebsiteSettingRequest.GroupItem item);
    WebsiteSettingResponse updateGroup(Long adminId, Long id, WebsiteSettingRequest.GroupItem item);
    WebsiteSettingResponse deleteGroup(Long adminId, Long id);

    /* ---- menu service names ---- */
    WebsiteSettingResponse addMenuService(Long adminId, WebsiteSettingRequest.ServiceItem item);
    WebsiteSettingResponse updateMenuService(Long adminId, Long id, WebsiteSettingRequest.ServiceItem item);
    WebsiteSettingResponse deleteMenuService(Long adminId, Long id);

    /* ---- opening hours (one day) and appointment slots ---- */
    WebsiteSettingResponse updateHour(Long adminId, String day, WebsiteSettingRequest.HourItem item);
    WebsiteSettingResponse addSlot(Long adminId, String slot);
    WebsiteSettingResponse deleteSlot(Long adminId, String slot);
}