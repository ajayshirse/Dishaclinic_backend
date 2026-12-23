package com.dishaclinic.dto.response;

import com.dishaclinic.entity.WebsiteSetting;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Website Settings as JSON, in the same flat shape the CMS already uses (name, short, subtitle, about, logo, favicon, siteUrl, year, phone,
 * phoneDisplay, whatsapp, waText, email, address, mapsLink, mapsEmbed, hours, callAhead, hoursByDay, slots, closedDays, social,
 * serviceGroups, menuServices, footerServices, ogImage). Child rows also carry an "id" (used by the item endpoints; the CMS ignores it),
 * and four extra fields describe the row: status, hasUnpublishedChanges, updatedAt, publishedAt.
 * Text that is not filled in comes back as "" and lists as [], never null.
 */
public class WebsiteSettingResponse {

    private final Long id;
    private final String status;
    private final boolean hasUnpublishedChanges;
    private final Instant updatedAt;
    private final Instant publishedAt;

    private final String name;
    private final String shortName;
    private final String subtitle;
    private final String about;
    private final String logo;
    private final String favicon;
    private final String siteUrl;
    private final Integer year;

    private final String phone;
    private final String phoneDisplay;
    private final String whatsapp;
    private final String waText;
    private final String email;
    private final String address;
    private final String mapsLink;
    private final String mapsEmbed;

    private final String hours;
    private final String callAhead;
    private final List<Hour> hoursByDay = new ArrayList<>();
    private final List<String> slots;
    private final List<Integer> closedDays;

    private final List<Social> social = new ArrayList<>();
    private final List<Group> serviceGroups = new ArrayList<>();
    private final List<MenuItem> menuServices = new ArrayList<>();
    private final List<String> footerServices;

    private final String ogImage;

    /** Build this inside the service transaction (the lists are lazy). publishedAt = when the live copy was last published (may be null). */
    public WebsiteSettingResponse(WebsiteSetting s, Instant publishedAt) {
        this.id = s.getId();
        this.status = s.getStatus();
        this.hasUnpublishedChanges = s.isUnpublishedChanges();
        this.updatedAt = s.getUpdatedAt();
        this.publishedAt = publishedAt;

        this.name = s(s.getName());
        this.shortName = s(s.getShortName());
        this.subtitle = s(s.getSubtitle());
        this.about = s(s.getAbout());
        this.logo = s(s.getLogo());
        this.favicon = s(s.getFavicon());
        this.siteUrl = s(s.getSiteUrl());
        this.year = s.getYear();

        this.phone = s(s.getPhone());
        this.phoneDisplay = s(s.getPhoneDisplay());
        this.whatsapp = s(s.getWhatsapp());
        this.waText = s(s.getWaText());
        this.email = s(s.getEmail());
        this.address = s(s.getAddress());
        this.mapsLink = s(s.getMapsLink());
        this.mapsEmbed = s(s.getMapsEmbed());

        this.hours = s(s.getHours());
        this.callAhead = s(s.getCallAhead());
        for (WebsiteSetting.OpeningHour h : s.getHoursByDay()) hoursByDay.add(new Hour(h));
        this.slots = new ArrayList<>(s.getSlots());
        this.closedDays = new ArrayList<>(s.getClosedDays());

        for (WebsiteSetting.SocialLink l : s.getSocial()) social.add(new Social(l));
        for (WebsiteSetting.ServiceGroup g : s.getServiceGroups()) serviceGroups.add(new Group(g));
        for (WebsiteSetting.MenuService m : s.getMenuServices()) menuServices.add(new MenuItem(m.getId(), m.getSlug(), m.getLabel()));
        this.footerServices = new ArrayList<>(s.getFooterServices());

        this.ogImage = s(s.getOgImage());
    }

    private static String s(String v) { return v == null ? "" : v; }

    public Long getId() { return id; }
    public String getStatus() { return status; }
    public boolean isHasUnpublishedChanges() { return hasUnpublishedChanges; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public String getName() { return name; }
    /** JSON name is "short" (the CMS field name). */
    public String getShort() { return shortName; }
    public String getSubtitle() { return subtitle; }
    public String getAbout() { return about; }
    public String getLogo() { return logo; }
    public String getFavicon() { return favicon; }
    public String getSiteUrl() { return siteUrl; }
    public Integer getYear() { return year; }
    public String getPhone() { return phone; }
    public String getPhoneDisplay() { return phoneDisplay; }
    public String getWhatsapp() { return whatsapp; }
    public String getWaText() { return waText; }
    public String getEmail() { return email; }
    public String getAddress() { return address; }
    public String getMapsLink() { return mapsLink; }
    public String getMapsEmbed() { return mapsEmbed; }
    public String getHours() { return hours; }
    public String getCallAhead() { return callAhead; }
    public List<Hour> getHoursByDay() { return hoursByDay; }
    public List<String> getSlots() { return slots; }
    public List<Integer> getClosedDays() { return closedDays; }
    public List<Social> getSocial() { return social; }
    public List<Group> getServiceGroups() { return serviceGroups; }
    public List<MenuItem> getMenuServices() { return menuServices; }
    public List<String> getFooterServices() { return footerServices; }
    public String getOgImage() { return ogImage; }

    /* ================= nested response items ================= */

    public static class Hour {
        private final Long id;
        private final String day;
        private final String open;
        private final String close;
        private final boolean closed;

        public Hour(WebsiteSetting.OpeningHour h) {
            this.id = h.getId();
            this.day = h.getDayName();
            this.open = s(h.getOpenTime());
            this.close = s(h.getCloseTime());
            this.closed = h.isClosed();
        }

        public Long getId() { return id; }
        public String getDay() { return day; }
        public String getOpen() { return open; }
        public String getClose() { return close; }
        public boolean isClosed() { return closed; }
    }

    public static class Social {
        private final Long id;
        private final String label;
        private final String url;

        public Social(WebsiteSetting.SocialLink l) {
            this.id = l.getId();
            this.label = l.getLabel();
            this.url = s(l.getUrl());
        }

        public Long getId() { return id; }
        public String getLabel() { return label; }
        public String getUrl() { return url; }
    }

    /** A service link ({slug, label}); used for the items of a group. */
    public static class MenuItem {
        private final Long id;
        private final String slug;
        private final String label;

        public MenuItem(Long id, String slug, String label) {
            this.id = id;
            this.slug = slug;
            this.label = label;
        }

        public Long getId() { return id; }
        public String getSlug() { return slug; }
        public String getLabel() { return label; }
    }

    public static class Group {
        private final Long id;
        private final String title;
        private final List<MenuItem> items = new ArrayList<>();

        public Group(WebsiteSetting.ServiceGroup g) {
            this.id = g.getId();
            this.title = g.getTitle();
            for (WebsiteSetting.ServiceGroupItem i : g.getItems()) items.add(new MenuItem(i.getId(), i.getSlug(), i.getLabel()));
        }

        public Long getId() { return id; }
        public String getTitle() { return title; }
        public List<MenuItem> getItems() { return items; }
    }
}