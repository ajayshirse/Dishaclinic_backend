package com.dishaclinic.controller;

import com.dishaclinic.dto.request.WebsiteSettingRequest;
import com.dishaclinic.dto.response.WebsiteSettingResponse;
import com.dishaclinic.service.SettingsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Website Settings.
 * Admin endpoints (/api/website-settings/**) need the login cookie, because SecurityConfig makes every /api path except the ones it lists
 * authenticated. The public website reads GET /api/public/website-settings, which SecurityConfig must list as public (see the notes).
 */
@RestController
@RequestMapping("/api")
public class SettingsController {

    @Autowired
    private SettingsService settingsService;

    /* ---------------- public website ---------------- */

    /** The published settings. 404 until the admin has pressed "Publish settings" once. Cached for a minute. */
    @GetMapping("/public/website-settings")
    public ResponseEntity<WebsiteSettingResponse> published() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic()).body(settingsService.getPublished());
    }

    /** The logo / favicon / social image. Public on purpose (an <img> tag cannot send a login); the key is random and changes with every upload. */
    @GetMapping("/public/website-images/{key}")
    public ResponseEntity<byte[]> image(@PathVariable String key) {
        com.dishaclinic.entity.WebsiteSetting.Image img = settingsService.findImage(key);
        if (img == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(img.getContentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(img.getData());
    }

    /* ---------------- admin: all settings ---------------- */

    /** Everything the CMS editor shows (the draft). */
    @GetMapping("/website-settings")
    public WebsiteSettingResponse get() {
        return settingsService.getDraft();
    }

    /** Updates every section present in the body. */
    @PutMapping("/website-settings")
    public WebsiteSettingResponse update(Authentication auth, @RequestBody WebsiteSettingRequest request) {
        return settingsService.updateAll(id(auth), request);
    }

    /** section = identity | contact | hours | social | navigation | seo (or the CMS step ids id | ct | hr | so | nv | sd). */
    @PutMapping("/website-settings/sections/{section}")
    public WebsiteSettingResponse updateSection(Authentication auth, @PathVariable String section, @RequestBody WebsiteSettingRequest request) {
        return settingsService.updateSection(id(auth), section, request);
    }

    @PostMapping("/website-settings/publish")
    public WebsiteSettingResponse publish(Authentication auth) {
        return settingsService.publish(id(auth));
    }

    @PostMapping("/website-settings/discard")
    public WebsiteSettingResponse discard(Authentication auth) {
        return settingsService.discardDraft(id(auth));
    }

    /** field = logo | favicon | ogImage. Form-data (multipart), part name "file". The saved URL is put into the draft. */
    @PostMapping(value = "/website-settings/images/{field}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public WebsiteSettingResponse uploadImage(Authentication auth, @PathVariable String field, @RequestPart("file") MultipartFile file) {
        return settingsService.uploadImage(id(auth), field, file);
    }

    /* ---------------- admin: social links ---------------- */

    @GetMapping("/website-settings/social")
    public List<WebsiteSettingResponse.Social> listSocial() {
        return settingsService.getDraft().getSocial();
    }

    @PostMapping("/website-settings/social")
    public WebsiteSettingResponse addSocial(Authentication auth, @RequestBody WebsiteSettingRequest.SocialItem item) {
        return settingsService.addSocial(id(auth), item);
    }

    @PutMapping("/website-settings/social/{itemId}")
    public WebsiteSettingResponse updateSocial(Authentication auth, @PathVariable Long itemId, @RequestBody WebsiteSettingRequest.SocialItem item) {
        return settingsService.updateSocial(id(auth), itemId, item);
    }

    @DeleteMapping("/website-settings/social/{itemId}")
    public WebsiteSettingResponse deleteSocial(Authentication auth, @PathVariable Long itemId) {
        return settingsService.deleteSocial(id(auth), itemId);
    }

    /* ---------------- admin: header "Services" dropdown groups ---------------- */

    @GetMapping("/website-settings/service-groups")
    public List<WebsiteSettingResponse.Group> listGroups() {
        return settingsService.getDraft().getServiceGroups();
    }

    @PostMapping("/website-settings/service-groups")
    public WebsiteSettingResponse addGroup(Authentication auth, @RequestBody WebsiteSettingRequest.GroupItem item) {
        return settingsService.addGroup(id(auth), item);
    }

    @PutMapping("/website-settings/service-groups/{itemId}")
    public WebsiteSettingResponse updateGroup(Authentication auth, @PathVariable Long itemId, @RequestBody WebsiteSettingRequest.GroupItem item) {
        return settingsService.updateGroup(id(auth), itemId, item);
    }

    @DeleteMapping("/website-settings/service-groups/{itemId}")
    public WebsiteSettingResponse deleteGroup(Authentication auth, @PathVariable Long itemId) {
        return settingsService.deleteGroup(id(auth), itemId);
    }

    /* ---------------- admin: menu service names ---------------- */

    @GetMapping("/website-settings/menu-services")
    public List<WebsiteSettingResponse.MenuItem> listMenuServices() {
        return settingsService.getDraft().getMenuServices();
    }

    @PostMapping("/website-settings/menu-services")
    public WebsiteSettingResponse addMenuService(Authentication auth, @RequestBody WebsiteSettingRequest.ServiceItem item) {
        return settingsService.addMenuService(id(auth), item);
    }

    @PutMapping("/website-settings/menu-services/{itemId}")
    public WebsiteSettingResponse updateMenuService(Authentication auth, @PathVariable Long itemId, @RequestBody WebsiteSettingRequest.ServiceItem item) {
        return settingsService.updateMenuService(id(auth), itemId, item);
    }

    @DeleteMapping("/website-settings/menu-services/{itemId}")
    public WebsiteSettingResponse deleteMenuService(Authentication auth, @PathVariable Long itemId) {
        return settingsService.deleteMenuService(id(auth), itemId);
    }

    /* ---------------- admin: opening hours and appointment slots ---------------- */

    @GetMapping("/website-settings/hours")
    public List<WebsiteSettingResponse.Hour> listHours() {
        return settingsService.getDraft().getHoursByDay();
    }

    /** day = Monday ... Sunday (not case sensitive). Body: { "open": "10:00 AM", "close": "9:00 PM", "closed": false }. */
    @PutMapping("/website-settings/hours/{day}")
    public WebsiteSettingResponse updateHour(Authentication auth, @PathVariable String day, @RequestBody WebsiteSettingRequest.HourItem item) {
        return settingsService.updateHour(id(auth), day, item);
    }

    @GetMapping("/website-settings/slots")
    public List<String> listSlots() {
        return settingsService.getDraft().getSlots();
    }

    /** Body: { "slot": "09:00 AM" }. */
    @PostMapping("/website-settings/slots")
    public WebsiteSettingResponse addSlot(Authentication auth, @RequestBody Map<String, String> body) {
        return settingsService.addSlot(id(auth), body.get("slot"));
    }

    /** The slot as text in the URL, e.g. /slots/09:00%20AM. */
    @DeleteMapping("/website-settings/slots/{slot}")
    public WebsiteSettingResponse deleteSlot(Authentication auth, @PathVariable String slot) {
        return settingsService.deleteSlot(id(auth), slot);
    }

    private static Long id(Authentication auth) {
        return (Long) auth.getPrincipal();
    }
}