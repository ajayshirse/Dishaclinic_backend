package com.dishaclinic.service.impl;

import com.dishaclinic.dto.request.WebsiteSettingRequest;
import com.dishaclinic.dto.response.WebsiteSettingResponse;
import com.dishaclinic.entity.WebsiteSetting;
import com.dishaclinic.repository.WebsiteSettingRepository;
import com.dishaclinic.service.ProfileService;
import com.dishaclinic.service.SettingsService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Website Settings. Every admin edit is saved in the DRAFT row; publish() copies it to the PUBLISHED row that the public website reads.
 * Validation collects all problems of a request and answers with ONE 400 (ResponseStatusException, like the other services), e.g.
 * "Validation failed: Clinic name is required. Phone must be 10 to 15 digits."
 * A field that is null in the request is left unchanged; a list that is sent replaces the saved list.
 */
@Service
public class SettingsServiceImpl implements SettingsService {

    private static final List<String> DAYS = List.of("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday");
    private static final Pattern URL = Pattern.compile("^https?://[^\\s<>\"']+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMAGE_PATH = Pattern.compile("^(?!//)(?!.*\\.\\.)[A-Za-z0-9_\\-./%]+$");
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PHONE = Pattern.compile("^\\+?\\d{10,15}$");
    private static final Pattern DIGITS = Pattern.compile("^\\d{10,15}$");
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final Pattern TIME = Pattern.compile("^(\\d{1,2}):([0-5]\\d)\\s*([AaPp][Mm])$");
    private static final Pattern IFRAME_SRC = Pattern.compile("src\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;   // 2 MB

    /**
     * Images are stored in the website_images table (LONGBLOB); the settings row keeps only this URL + the random key.
     */
    private static final String IMAGE_URL = "/api/public/website-images/";

    @Autowired
    private WebsiteSettingRepository repo;

    @PersistenceContext
    private EntityManager em;

    @Autowired
    private ProfileService profile;

    /* ================= read ================= */

    @Override
    @Transactional
    public WebsiteSettingResponse getDraft() {
        return response(draft());
    }

    @Override
    @Transactional(readOnly = true)
    public WebsiteSettingResponse getPublished() {
        WebsiteSetting p = repo.findByStatus(WebsiteSetting.PUBLISHED).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Website settings are not published yet."));
        return new WebsiteSettingResponse(p, p.getPublishedAt());
    }

    /* ================= update sections ================= */

    @Override
    @Transactional
    public WebsiteSettingResponse updateAll(Long adminId, WebsiteSettingRequest r) {
        WebsiteSetting s = draft();
        List<String> err = new ArrayList<>();
        identity(s, r, err);
        contact(s, r, err);
        hours(s, r, err);
        social(s, r, err);
        navigation(s, r, err);
        seo(s, r, err);
        fail(err);
        return saved(adminId, s, "all sections updated");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse updateSection(Long adminId, String section, WebsiteSettingRequest r) {
        WebsiteSetting s = draft();
        List<String> err = new ArrayList<>();
        String key = sectionKey(section);
        switch (key) {
            case "identity" -> identity(s, r, err);
            case "contact" -> contact(s, r, err);
            case "hours" -> hours(s, r, err);
            case "social" -> social(s, r, err);
            case "navigation" -> navigation(s, r, err);
            default -> seo(s, r, err);
        }
        fail(err);
        return saved(adminId, s, key + " updated");
    }

    private static String sectionKey(String section) {
        String k = section == null ? "" : section.trim().toLowerCase(Locale.ROOT);
        return switch (k) {
            case "identity", "id" -> "identity";
            case "contact", "ct" -> "contact";
            case "hours", "hr" -> "hours";
            case "social", "so" -> "social";
            case "navigation", "nav", "nv" -> "navigation";
            case "seo", "sd" -> "seo";
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Unknown section '" + section + "'. Use identity, contact, hours, social, navigation or seo.");
        };
    }

    /* ---- section 1: clinic identity ---- */
    private void identity(WebsiteSetting s, WebsiteSettingRequest r, List<String> err) {
        if (r.getName() != null) s.setName(req("Clinic name", r.getName(), 150, err));
        if (r.getShort() != null) s.setShortName(opt("Short name", r.getShort(), 50, err));
        if (r.getSubtitle() != null) s.setSubtitle(opt("Tagline", r.getSubtitle(), 200, err));
        if (r.getAbout() != null) s.setAbout(opt("Footer description", r.getAbout(), 600, err));
        if (r.getLogo() != null) s.setLogo(image("Logo", r.getLogo(), err));
        if (r.getFavicon() != null) s.setFavicon(image("Favicon", r.getFavicon(), err));
        if (r.getSiteUrl() != null) s.setSiteUrl(url("Website URL", r.getSiteUrl(), 255, true, err));
        if (r.getYear() != null) {
            String y = r.getYear().trim();
            if (y.isEmpty()) s.setYear(LocalDate.now().getYear());
            else if (!y.matches("^(19|20)\\d{2}$")) err.add("Footer year must be a 4-digit year.");
            else s.setYear(Integer.parseInt(y));
        }
    }

    /* ---- section 2: contact details ---- */
    private void contact(WebsiteSetting s, WebsiteSettingRequest r, List<String> err) {
        if (r.getPhone() != null) {
            String p = r.getPhone().replaceAll("[\\s\\-()]", "");
            if (!PHONE.matcher(p).matches())
                err.add("Phone must be 10 to 15 digits with an optional + country code (e.g. +919766815782).");
            s.setPhone(p);
        }
        if (r.getPhoneDisplay() != null) s.setPhoneDisplay(req("Display phone", r.getPhoneDisplay(), 30, err));
        if (r.getWhatsapp() != null) {
            String w = r.getWhatsapp().replaceAll("[\\s\\-+()]", "");
            if (!DIGITS.matcher(w).matches())
                err.add("WhatsApp number must be 10 to 15 digits only (e.g. 919766815782).");
            s.setWhatsapp(w);
        }
        if (r.getWaText() != null) s.setWaText(opt("WhatsApp message", r.getWaText(), 500, err));
        if (r.getEmail() != null) {
            String e = r.getEmail().trim();
            if (e.isEmpty()) err.add("E-mail is required.");
            else if (e.length() > 254 || !EMAIL.matcher(e).matches()) err.add("Enter a valid e-mail address.");
            s.setEmail(e);
        }
        if (r.getAddress() != null) s.setAddress(req("Address", r.getAddress(), 600, err));
        if (r.getMapsLink() != null) s.setMapsLink(url("Google Maps link", r.getMapsLink(), 500, false, err));
        if (r.getMapsEmbed() != null) {
            String m = r.getMapsEmbed().trim();
            Matcher src = IFRAME_SRC.matcher(m);
            if (m.toLowerCase(Locale.ROOT).contains("<iframe") && src.find())
                m = src.group(1);   // admin pasted the whole <iframe> code
            s.setMapsEmbed(url("Google Maps embed URL", m, 1500, false, err));
        }
    }

    /* ---- section 3: hours, slots, closed days ---- */
    private void hours(WebsiteSetting s, WebsiteSettingRequest r, List<String> err) {
        if (r.getHours() != null) s.setHours(opt("Footer hours text", r.getHours(), 150, err));
        if (r.getCallAhead() != null) s.setCallAhead(opt("Call-ahead text", r.getCallAhead(), 150, err));
        if (r.getHoursByDay() != null) {
            if (r.getHoursByDay().size() > 7) err.add("Opening hours can have at most 7 days.");
            List<WebsiteSetting.OpeningHour> list = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (WebsiteSettingRequest.HourItem h : r.getHoursByDay()) {
                WebsiteSetting.OpeningHour o = hour(h, err);
                if (o == null) continue;
                if (!seen.add(o.getDayName())) err.add(o.getDayName() + " is listed twice in the opening hours.");
                o.setSortOrder(list.size());
                list.add(o);
            }
            s.getHoursByDay().clear();
            s.getHoursByDay().addAll(list);
        }
        if (r.getSlots() != null) {
            if (r.getSlots().size() > 60) err.add("At most 60 appointment slots are allowed.");
            List<String> list = new ArrayList<>();
            Set<Integer> seen = new HashSet<>();
            for (String raw : r.getSlots()) {
                String t = time("Appointment slot", raw, err);
                if (t == null) {
                    if (raw == null || raw.isBlank()) err.add("An appointment slot is empty.");
                    continue;
                }
                if (!seen.add(minutes(t))) err.add("Appointment slot " + t + " is listed twice.");
                list.add(t);
            }
            s.getSlots().clear();
            s.getSlots().addAll(list);
        }
        if (r.getClosedDays() != null) {
            Set<Integer> days = new java.util.TreeSet<>();
            for (Integer d : r.getClosedDays()) {
                if (d == null || d < 0 || d > 6)
                    err.add("Closed days must be numbers from 0 (Sunday) to 6 (Saturday).");
                else days.add(d);
            }
            s.getClosedDays().clear();
            s.getClosedDays().addAll(days);
        }
    }

    /**
     * One opening-hours row, or null (and an error) when the day is not a weekday.
     */
    private WebsiteSetting.OpeningHour hour(WebsiteSettingRequest.HourItem h, List<String> err) {
        String day = h == null ? null : dayName(h.getDay());
        if (day == null) {
            err.add("Day must be one of Monday, Tuesday, Wednesday, Thursday, Friday, Saturday, Sunday.");
            return null;
        }
        boolean closed = Boolean.TRUE.equals(h.getClosed());
        String open = time(day + " opening time", h.getOpen(), err);
        String close = time(day + " closing time", h.getClose(), err);
        if (!closed) {
            if (open == null || close == null)
                err.add(day + " needs an opening and a closing time (or mark it Closed).");
            else if (minutes(close) <= minutes(open)) err.add(day + " closing time must be after the opening time.");
        }
        return new WebsiteSetting.OpeningHour(day, open, close, closed, 0);
    }

    /* ---- section 4: social media ---- */
    private void social(WebsiteSetting s, WebsiteSettingRequest r, List<String> err) {
        if (r.getSocial() == null) return;
        if (r.getSocial().size() > 20) err.add("At most 20 social links are allowed.");
        List<WebsiteSetting.SocialLink> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WebsiteSettingRequest.SocialItem i : r.getSocial()) {
            WebsiteSetting.SocialLink l = socialLink(i, err);
            if (!seen.add(l.getLabel().toLowerCase(Locale.ROOT)))
                err.add("Social network '" + l.getLabel() + "' is listed twice.");
            l.setSortOrder(list.size());
            list.add(l);
        }
        s.getSocial().clear();
        s.getSocial().addAll(list);
    }

    private WebsiteSetting.SocialLink socialLink(WebsiteSettingRequest.SocialItem i, List<String> err) {
        if (i == null) i = new WebsiteSettingRequest.SocialItem();
        String label = req("Social network name", i.getLabel(), 40, err);
        String u = i.getUrl() == null ? "" : i.getUrl().trim();
        if (u.isEmpty() || u.equals("#"))
            u = u.isEmpty() ? null : "#";   // "#" is the CMS placeholder for "not added yet"
        else u = url("Social URL for " + label, u, 500, false, err);
        return new WebsiteSetting.SocialLink(label, u, 0);
    }

    /* ---- section 5: navigation and footer links ---- */
    private void navigation(WebsiteSetting s, WebsiteSettingRequest r, List<String> err) {
        if (r.getServiceGroups() != null) {
            if (r.getServiceGroups().size() > 20) err.add("At most 20 service groups are allowed.");
            List<WebsiteSetting.ServiceGroup> list = new ArrayList<>();
            for (WebsiteSettingRequest.GroupItem g : r.getServiceGroups()) {
                WebsiteSetting.ServiceGroup grp = group(g, err);
                grp.setSortOrder(list.size());
                list.add(grp);
            }
            s.getServiceGroups().clear();
            s.getServiceGroups().addAll(list);
        }
        if (r.getMenuServices() != null) {
            if (r.getMenuServices().size() > 50) err.add("At most 50 menu services are allowed.");
            List<WebsiteSetting.MenuService> list = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (WebsiteSettingRequest.ServiceItem i : r.getMenuServices()) {
                WebsiteSetting.MenuService m = menuService(i, err);
                if (!seen.add(m.getSlug()))
                    err.add("Service '" + m.getSlug() + "' is listed twice in the menu services.");
                m.setSortOrder(list.size());
                list.add(m);
            }
            s.getMenuServices().clear();
            s.getMenuServices().addAll(list);
        }
        if (r.getFooterServices() != null) {
            if (r.getFooterServices().size() > 50) err.add("At most 50 footer services are allowed.");
            List<String> list = new ArrayList<>();
            for (String slug : r.getFooterServices()) {
                String v = slug == null ? "" : slug.trim();
                if (!SLUG.matcher(v).matches()) err.add("Footer service '" + v + "' is not a valid service slug.");
                else if (list.contains(v)) err.add("Footer service '" + v + "' is listed twice.");
                else list.add(v);
            }
            s.getFooterServices().clear();
            s.getFooterServices().addAll(list);
        }
    }

    private WebsiteSetting.ServiceGroup group(WebsiteSettingRequest.GroupItem g, List<String> err) {
        if (g == null) g = new WebsiteSettingRequest.GroupItem();
        WebsiteSetting.ServiceGroup grp = new WebsiteSetting.ServiceGroup(req("Group title", g.getTitle(), 100, err), 0);
        List<WebsiteSettingRequest.ServiceItem> items = g.getItems() == null ? List.of() : g.getItems();
        if (items.size() > 30) err.add("Group '" + grp.getTitle() + "' can have at most 30 services.");
        Set<String> seen = new HashSet<>();
        for (WebsiteSettingRequest.ServiceItem i : items) {
            WebsiteSetting.MenuService m = menuService(i, err);
            if (!seen.add(m.getSlug()))
                err.add("Service '" + m.getSlug() + "' is listed twice in group '" + grp.getTitle() + "'.");
            grp.getItems().add(new WebsiteSetting.ServiceGroupItem(m.getSlug(), m.getLabel(), grp.getItems().size()));
        }
        return grp;
    }

    private WebsiteSetting.MenuService menuService(WebsiteSettingRequest.ServiceItem i, List<String> err) {
        if (i == null) i = new WebsiteSettingRequest.ServiceItem();
        String slug = i.getSlug() == null ? "" : i.getSlug().trim();
        if (!SLUG.matcher(slug).matches())
            err.add("Service slug '" + slug + "' is not valid (lower-case letters, digits and hyphens, e.g. fistula-treatment).");
        return new WebsiteSetting.MenuService(slug, req("Menu label for '" + slug + "'", i.getLabel(), 100, err), 0);
    }

    /* ---- section 6: default SEO ---- */
    private void seo(WebsiteSetting s, WebsiteSettingRequest r, List<String> err) {
        if (r.getOgImage() != null) s.setOgImage(image("Default social sharing image", r.getOgImage(), err));
    }

    /* ================= publish / discard / upload ================= */

    @Override
    @Transactional
    public WebsiteSettingResponse publish(Long adminId) {
        WebsiteSetting d = draft();
        WebsiteSetting p = repo.findByStatus(WebsiteSetting.PUBLISHED).orElseGet(() -> {
            WebsiteSetting n = new WebsiteSetting();
            n.setStatus(WebsiteSetting.PUBLISHED);
            return n;
        });
        p.copyContentFrom(d);
        Instant now = Instant.now();
        p.setPublishedAt(now);
        p.setUpdatedAt(now);
        p.setUnpublishedChanges(false);
        repo.saveAndFlush(p);
        d.setUnpublishedChanges(false);
        repo.saveAndFlush(d);
        profile.record(adminId, "Website settings published", "Account", "Success");
        return response(d);
    }

    @Override
    @Transactional
    public WebsiteSettingResponse discardDraft(Long adminId) {
        WebsiteSetting p = repo.findByStatus(WebsiteSetting.PUBLISHED).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "Nothing is published yet, so there is nothing to go back to."));
        WebsiteSetting d = draft();
        d.copyContentFrom(p);
        d.setUnpublishedChanges(false);
        d.setUpdatedAt(Instant.now());
        repo.saveAndFlush(d);
        profile.record(adminId, "Website settings draft discarded", "Account", "Success");
        return response(d);
    }

    @Override
    @Transactional
    public WebsiteSettingResponse uploadImage(Long adminId, String field, MultipartFile file) {
        String f = field == null ? "" : field.trim().toLowerCase(Locale.ROOT);
        if (!f.equals("logo") && !f.equals("favicon") && !f.equals("ogimage"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown image field '" + field + "'. Use logo, favicon or ogImage.");
        if (file == null || file.isEmpty()) throw bad("Choose an image to upload.");
        if (file.getSize() > MAX_IMAGE_BYTES) throw bad("The image must be 2 MB or smaller.");
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the uploaded image.");
        }
        String ext = sniff(data);   // decided from the file bytes, not from the name or content type the browser sent
        if (ext == null) throw bad("Only PNG, JPG, GIF, WEBP or ICO images are allowed.");

        // the image bytes go into the website_images table (LONGBLOB); only the URL is saved in the settings row
        String key = UUID.randomUUID().toString();
        em.persist(new WebsiteSetting.Image(key, f.equals("ogimage") ? "ogImage" : f, mime(ext), data));
        String url = IMAGE_URL + key;
        WebsiteSetting s = draft();
        String old;
        switch (f) {
            case "logo" -> {
                old = s.getLogo();
                s.setLogo(url);
            }
            case "favicon" -> {
                old = s.getFavicon();
                s.setFavicon(url);
            }
            default -> {
                old = s.getOgImage();
                s.setOgImage(url);
            }
        }
        WebsiteSettingResponse res = saved(adminId, s, f + " image uploaded");
        dropIfUnused(old);
        return res;
    }

    private static String sniff(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpg";
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "gif";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P')
            return "webp";
        if (b.length >= 4 && b[0] == 0 && b[1] == 0 && b[2] == 1 && b[3] == 0) return "ico";
        return null;
    }

    private static String mime(String ext) {
        return switch (ext) {
            case "png" -> "image/png";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "ico" -> "image/x-icon";
            default -> "image/jpeg";
        };
    }

    /**
     * Deletes a replaced image row, unless the draft or the published settings still use it (published stays until "Publish").
     */
    private void dropIfUnused(String url) {
        if (url == null || !url.startsWith(IMAGE_URL)) return;
        for (WebsiteSetting x : repo.findAll())
            if (url.equals(x.getLogo()) || url.equals(x.getFavicon()) || url.equals(x.getOgImage())) return;
        WebsiteSetting.Image img = em.find(WebsiteSetting.Image.class, url.substring(IMAGE_URL.length()));
        if (img != null) em.remove(img);
    }

    @Override
    @Transactional(readOnly = true)
    public WebsiteSetting.Image findImage(String key) {
        return key == null || key.isBlank() ? null : em.find(WebsiteSetting.Image.class, key);
    }

    /* ================= social links ================= */

    @Override
    @Transactional
    public WebsiteSettingResponse addSocial(Long adminId, WebsiteSettingRequest.SocialItem item) {
        WebsiteSetting s = draft();
        List<String> err = new ArrayList<>();
        WebsiteSetting.SocialLink l = socialLink(item, err);
        if (s.getSocial().size() >= 20) err.add("At most 20 social links are allowed.");
        if (s.getSocial().stream().anyMatch(x -> x.getLabel().equalsIgnoreCase(l.getLabel())))
            err.add("Social network '" + l.getLabel() + "' already exists.");
        fail(err);
        l.setSortOrder(s.getSocial().size());
        s.getSocial().add(l);
        return saved(adminId, s, "social link added");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse updateSocial(Long adminId, Long id, WebsiteSettingRequest.SocialItem item) {
        WebsiteSetting s = draft();
        WebsiteSetting.SocialLink l = s.getSocial().stream().filter(x -> x.getId().equals(id)).findFirst()
                .orElseThrow(() -> notFound("Social link"));
        List<String> err = new ArrayList<>();
        WebsiteSetting.SocialLink n = socialLink(item, err);
        if (s.getSocial().stream().anyMatch(x -> !x.getId().equals(id) && x.getLabel().equalsIgnoreCase(n.getLabel())))
            err.add("Social network '" + n.getLabel() + "' already exists.");
        fail(err);
        l.setLabel(n.getLabel());
        l.setUrl(n.getUrl());
        return saved(adminId, s, "social link updated");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse deleteSocial(Long adminId, Long id) {
        WebsiteSetting s = draft();
        if (!s.getSocial().removeIf(x -> x.getId().equals(id))) throw notFound("Social link");
        for (int i = 0; i < s.getSocial().size(); i++) s.getSocial().get(i).setSortOrder(i);
        return saved(adminId, s, "social link removed");
    }

    /* ================= service groups ================= */

    @Override
    @Transactional
    public WebsiteSettingResponse addGroup(Long adminId, WebsiteSettingRequest.GroupItem item) {
        WebsiteSetting s = draft();
        List<String> err = new ArrayList<>();
        WebsiteSetting.ServiceGroup g = group(item, err);
        if (s.getServiceGroups().size() >= 20) err.add("At most 20 service groups are allowed.");
        fail(err);
        g.setSortOrder(s.getServiceGroups().size());
        s.getServiceGroups().add(g);
        return saved(adminId, s, "service group added");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse updateGroup(Long adminId, Long id, WebsiteSettingRequest.GroupItem item) {
        WebsiteSetting s = draft();
        WebsiteSetting.ServiceGroup g = s.getServiceGroups().stream().filter(x -> x.getId().equals(id)).findFirst()
                .orElseThrow(() -> notFound("Service group"));
        List<String> err = new ArrayList<>();
        WebsiteSetting.ServiceGroup n = group(item, err);
        fail(err);
        g.setTitle(n.getTitle());
        g.getItems().clear();
        g.getItems().addAll(n.getItems());
        return saved(adminId, s, "service group updated");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse deleteGroup(Long adminId, Long id) {
        WebsiteSetting s = draft();
        if (!s.getServiceGroups().removeIf(x -> x.getId().equals(id))) throw notFound("Service group");
        for (int i = 0; i < s.getServiceGroups().size(); i++) s.getServiceGroups().get(i).setSortOrder(i);
        return saved(adminId, s, "service group removed");
    }

    /* ================= menu services ================= */

    @Override
    @Transactional
    public WebsiteSettingResponse addMenuService(Long adminId, WebsiteSettingRequest.ServiceItem item) {
        WebsiteSetting s = draft();
        List<String> err = new ArrayList<>();
        WebsiteSetting.MenuService m = menuService(item, err);
        if (s.getMenuServices().size() >= 50) err.add("At most 50 menu services are allowed.");
        if (s.getMenuServices().stream().anyMatch(x -> x.getSlug().equals(m.getSlug())))
            err.add("Service '" + m.getSlug() + "' already has a menu name.");
        fail(err);
        m.setSortOrder(s.getMenuServices().size());
        s.getMenuServices().add(m);
        return saved(adminId, s, "menu service added");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse updateMenuService(Long adminId, Long id, WebsiteSettingRequest.ServiceItem item) {
        WebsiteSetting s = draft();
        WebsiteSetting.MenuService m = s.getMenuServices().stream().filter(x -> x.getId().equals(id)).findFirst()
                .orElseThrow(() -> notFound("Menu service"));
        List<String> err = new ArrayList<>();
        WebsiteSetting.MenuService n = menuService(item, err);
        if (s.getMenuServices().stream().anyMatch(x -> !x.getId().equals(id) && x.getSlug().equals(n.getSlug())))
            err.add("Service '" + n.getSlug() + "' already has a menu name.");
        fail(err);
        m.setSlug(n.getSlug());
        m.setLabel(n.getLabel());
        return saved(adminId, s, "menu service updated");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse deleteMenuService(Long adminId, Long id) {
        WebsiteSetting s = draft();
        if (!s.getMenuServices().removeIf(x -> x.getId().equals(id))) throw notFound("Menu service");
        for (int i = 0; i < s.getMenuServices().size(); i++) s.getMenuServices().get(i).setSortOrder(i);
        return saved(adminId, s, "menu service removed");
    }

    /* ================= one day of hours / appointment slots ================= */

    @Override
    @Transactional
    public WebsiteSettingResponse updateHour(Long adminId, String day, WebsiteSettingRequest.HourItem item) {
        String d = dayName(day);
        if (d == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown day '" + day + "'.");
        WebsiteSetting s = draft();
        WebsiteSettingRequest.HourItem in = item == null ? new WebsiteSettingRequest.HourItem() : item;
        in.setDay(d);   // the day in the URL wins
        List<String> err = new ArrayList<>();
        WebsiteSetting.OpeningHour n = hour(in, err);
        fail(err);
        WebsiteSetting.OpeningHour h = s.getHoursByDay().stream().filter(x -> x.getDayName().equals(d)).findFirst().orElse(null);
        if (h == null) {
            n.setSortOrder(s.getHoursByDay().size());
            s.getHoursByDay().add(n);
        } else {
            h.setOpenTime(n.getOpenTime());
            h.setCloseTime(n.getCloseTime());
            h.setClosed(n.isClosed());
        }
        return saved(adminId, s, d + " hours updated");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse addSlot(Long adminId, String slot) {
        WebsiteSetting s = draft();
        List<String> err = new ArrayList<>();
        String t = time("Appointment slot", slot, err);
        if (t == null && err.isEmpty()) err.add("Appointment slot is required.");
        fail(err);
        if (s.getSlots().size() >= 60) throw bad("At most 60 appointment slots are allowed.");
        if (s.getSlots().stream().anyMatch(x -> minutes(x) == minutes(t)))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Appointment slot " + t + " already exists.");
        s.getSlots().add(t);
        s.getSlots().sort(Comparator.comparingInt(SettingsServiceImpl::minutes));
        return saved(adminId, s, "appointment slot added");
    }

    @Override
    @Transactional
    public WebsiteSettingResponse deleteSlot(Long adminId, String slot) {
        WebsiteSetting s = draft();
        List<String> err = new ArrayList<>();
        String t = time("Appointment slot", slot, err);
        if (t == null && err.isEmpty()) err.add("Appointment slot is required.");
        fail(err);
        if (!s.getSlots().removeIf(x -> minutes(x) == minutes(t))) throw notFound("Appointment slot");
        return saved(adminId, s, "appointment slot removed");
    }

    /* ================= helpers ================= */

    /**
     * The draft row; created from the clinic's current default values the first time.
     */
    private WebsiteSetting draft() {
        return repo.findByStatus(WebsiteSetting.DRAFT).orElseGet(() -> repo.save(defaults()));
    }

    private WebsiteSettingResponse response(WebsiteSetting s) {
        Instant published = WebsiteSetting.PUBLISHED.equals(s.getStatus()) ? s.getPublishedAt()
                : repo.findByStatus(WebsiteSetting.PUBLISHED).map(WebsiteSetting::getPublishedAt).orElse(null);
        return new WebsiteSettingResponse(s, published);
    }

    private WebsiteSettingResponse saved(Long adminId, WebsiteSetting s, String what) {
        s.touch(adminId);
        repo.saveAndFlush(s);   // flush so that new child rows already have their ids in the response
        profile.record(adminId, "Website settings: " + what, "Account", "Success");
        return response(s);
    }

    private static void fail(List<String> err) {
        if (!err.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Validation failed: " + String.join(" ", err));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException notFound(String what) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, what + " not found.");
    }

    /**
     * Required text, trimmed.
     */
    private static String req(String label, String v, int max, List<String> err) {
        String t = v == null ? "" : v.trim();
        if (t.isEmpty()) err.add(label + " is required.");
        else if (t.length() > max) err.add(label + " can be at most " + max + " characters.");
        return t;
    }

    /**
     * Optional text, trimmed; "" becomes null.
     */
    private static String opt(String label, String v, int max, List<String> err) {
        String t = v == null ? "" : v.trim();
        if (t.length() > max) err.add(label + " can be at most " + max + " characters.");
        return t.isEmpty() ? null : t;
    }

    private static String url(String label, String v, int max, boolean required, List<String> err) {
        String t = v == null ? "" : v.trim();
        if (t.isEmpty()) {
            if (required) err.add(label + " is required.");
            return null;
        }
        if (t.length() > max) err.add(label + " can be at most " + max + " characters.");
        else if (!URL.matcher(t).matches()) err.add(label + " must start with http:// or https://.");
        return t;
    }

    /**
     * Image path or URL: https://..., /uploads/website/x.png or assets/img/x.png. No data: URLs, no "..", nothing else.
     */
    private static String image(String label, String v, List<String> err) {
        String t = v == null ? "" : v.trim();
        if (t.isEmpty()) return null;
        if (t.length() > 500) err.add(label + " path can be at most 500 characters.");
        else if (!URL.matcher(t).matches() && !IMAGE_PATH.matcher(t).matches())
            err.add(label + " must be an image URL (http/https) or a file path such as /uploads/website/logo.png.");
        return t;
    }

    /**
     * "10:00 AM" style time, normalised (upper-case AM/PM, one space). null when blank; an error is added when it is not a valid time.
     */
    private static String time(String label, String v, List<String> err) {
        String t = v == null ? "" : v.trim();
        if (t.isEmpty()) return null;
        Matcher m = TIME.matcher(t);
        if (!m.matches() || Integer.parseInt(m.group(1)) < 1 || Integer.parseInt(m.group(1)) > 12) {
            err.add(label + " '" + t + "' is not a valid time. Use the format 10:00 AM.");
            return null;
        }
        return m.group(1) + ":" + m.group(2) + " " + m.group(3).toUpperCase(Locale.ROOT);
    }

    /**
     * Minutes after midnight of a time that time() already normalised.
     */
    private static int minutes(String t) {
        Matcher m = TIME.matcher(t);
        if (!m.matches()) return 0;
        int h = Integer.parseInt(m.group(1)) % 12;
        if (m.group(3).equalsIgnoreCase("PM")) h += 12;
        return h * 60 + Integer.parseInt(m.group(2));
    }

    private static String dayName(String v) {
        if (v == null) return null;
        for (String d : DAYS) if (d.equalsIgnoreCase(v.trim())) return d;
        return null;
    }

    /* ================= default values (the clinic's current website content) ================= */

    private static WebsiteSetting defaults() {
        WebsiteSetting s = new WebsiteSetting();
        s.setStatus(WebsiteSetting.DRAFT);
        s.setName("DISHA Advanced Surgical & Laser Piles Clinic");
        s.setShortName("DISHA");
        s.setSubtitle("Advanced Surgical & Laser Piles Clinic");
        s.setAbout("Journey towards better life. Advanced laser piles and laparoscopic surgery in Pune by Dr. Abhijeet Suresh Shinde.");
        s.setLogo("assets/img/emblem.png");
        s.setFavicon("assets/img/favicon.png");
        s.setSiteUrl("https://dishasurgicalclinic.com");
        s.setYear(LocalDate.now().getYear());
        s.setPhone("+919766815782");
        s.setPhoneDisplay("+91 97668 15782");
        s.setWhatsapp("919766815782");
        s.setWaText("Hello, I would like to enquire");
        s.setEmail("surgeon@dishasurgicalclinic.com");
        s.setAddress("1st Floor, OPD No. 2, Survey No. 22/2, Ganga Altus, F Building, Cherry Life, Near Manipal Hospital, Thite Nagar, Kharadi, Pune, Maharashtra 411014");
        s.setMapsLink("https://maps.app.goo.gl/dh9mbhsyUwVJ43zh7");
        s.setMapsEmbed("https://www.google.com/maps?q=Ganga+Altus+Cherry+Life+Thite+Nagar+Kharadi+Pune+411014&output=embed");
        s.setHours("Daily: 10:00 AM \u2013 9:00 PM");
        s.setCallAhead("Call ahead for appointments");
        for (int i = 0; i < DAYS.size(); i++)
            s.getHoursByDay().add(new WebsiteSetting.OpeningHour(DAYS.get(i), "10:00 AM", "9:00 PM", false, i));
        s.getSlots().addAll(List.of("10:00 AM", "11:00 AM", "12:00 PM", "01:00 PM", "02:00 PM", "03:00 PM", "04:00 PM", "05:00 PM", "06:00 PM", "07:00 PM", "08:00 PM"));
        String[] networks = {"Instagram", "Facebook", "LinkedIn", "YouTube"};
        String[] links = {"https://www.instagram.com/dishasurgicalclinic/",
                "https://www.facebook.com/DishaAdvancedSurgicalandLaserPilesClinic",
                "https://www.linkedin.com/company/disha-advanced-surgical-and-laser-piles-clinic/",
                "https://youtube.com/@dishasurgicalclinic"};
        for (int i = 0; i < networks.length; i++) s.getSocial().add(new WebsiteSetting.SocialLink(networks[i], links[i], i));

        WebsiteSetting.ServiceGroup anorectal = new WebsiteSetting.ServiceGroup("Anorectal Surgeries", 0);
        anorectal.getItems().add(new WebsiteSetting.ServiceGroupItem("piles-treatment-specialist-kharadi-pune", "Piles (Haemorrhoid) Treatment", 0));
        anorectal.getItems().add(new WebsiteSetting.ServiceGroupItem("fissure-treatment-specialist-kharadi-pune", "Anal Fissure Treatment", 1));
        anorectal.getItems().add(new WebsiteSetting.ServiceGroupItem("fistula-treatment-specialist-kharadi-pune", "Anal Fistula Treatment", 2));
        anorectal.getItems().add(new WebsiteSetting.ServiceGroupItem("pilonidal-sinus-treatment-specialist-kharadi-pune", "Pilonidal Sinus Treatment", 3));
        WebsiteSetting.ServiceGroup lap = new WebsiteSetting.ServiceGroup("Laparoscopic & Abdominal Surgeries", 1);
        lap.getItems().add(new WebsiteSetting.ServiceGroupItem("gallbladder-stone-surgery-specialist-kharadi-pune", "Gallbladder Stone Surgery", 0));
        lap.getItems().add(new WebsiteSetting.ServiceGroupItem("hernia-surgery-specialist-kharadi-pune", "Hernia Repair Surgery", 1));
        lap.getItems().add(new WebsiteSetting.ServiceGroupItem("appendix-surgery-specialist-kharadi-pune", "Appendix Surgery", 2));
        s.getServiceGroups().add(anorectal);
        s.getServiceGroups().add(lap);

        String[][] menu = {{"piles-treatment-specialist-kharadi-pune", "Piles (Haemorrhoids)"}, {"fissure-treatment-specialist-kharadi-pune", "Fissure in Ano"},
                {"fistula-treatment-specialist-kharadi-pune", "Fistula in Ano"}, {"pilonidal-sinus-treatment-specialist-kharadi-pune", "Pilonidal Sinus"}, {"hernia-surgery-specialist-kharadi-pune", "Hernia"},
                {"appendix-surgery-specialist-kharadi-pune", "Appendix"}, {"gallbladder-stone-surgery-specialist-kharadi-pune", "Gallbladder"}};
        for (int i = 0; i < menu.length; i++)
            s.getMenuServices().add(new WebsiteSetting.MenuService(menu[i][0], menu[i][1], i));
        s.getFooterServices().addAll(List.of("piles-treatment-specialist-kharadi-pune", "fissure-treatment-specialist-kharadi-pune", "fistula-treatment-specialist-kharadi-pune",
                "gallbladder-stone-surgery-specialist-kharadi-pune", "hernia-surgery-specialist-kharadi-pune", "appendix-surgery-specialist-kharadi-pune"));
        s.setOgImage("assets/img/hero-1.jpg");
        return s;
    }
}