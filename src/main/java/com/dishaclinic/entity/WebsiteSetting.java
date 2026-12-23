package com.dishaclinic.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Website Settings. The module keeps exactly TWO rows in website_settings:
 *   DRAFT      what the admin edits in the CMS (every save lands here)
 *   PUBLISHED  a copy of the draft taken when "Publish settings" is pressed; this is what the public website reads
 * The one-to-many parts (opening hours, social links, service groups, menu services) are small child entities declared below as
 * static nested classes, so this module needs only this single entity file. Lists of plain values (slots, closed days, footer services)
 * are element collections.
 */
@Entity
@Table(name = "website_settings", uniqueConstraints = @UniqueConstraint(name = "uk_website_settings_status", columnNames = "status"))
public class WebsiteSetting {

    public static final String DRAFT = "DRAFT";
    public static final String PUBLISHED = "PUBLISHED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** DRAFT or PUBLISHED. */
    @Column(nullable = false, length = 10)
    private String status;

    /* ---- 1. Clinic identity ---- */
    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "short_name", length = 50)
    private String shortName;

    @Column(length = 200)
    private String subtitle;

    /** Footer description. */
    @Column(length = 600)
    private String about;

    /** Image path or URL only (e.g. assets/img/emblem.png or /uploads/website/x.png). The file itself is never stored here. */
    @Column(length = 500)
    private String logo;

    @Column(length = 500)
    private String favicon;

    @Column(name = "site_url", length = 255)
    private String siteUrl;

    @Column(name = "footer_year")
    private Integer year;

    /* ---- 2. Contact details ---- */
    @Column(length = 20)
    private String phone;

    @Column(name = "phone_display", length = 30)
    private String phoneDisplay;

    @Column(length = 20)
    private String whatsapp;

    @Column(name = "wa_text", length = 500)
    private String waText;

    @Column(length = 254)
    private String email;

    @Column(length = 600)
    private String address;

    @Column(name = "maps_link", length = 500)
    private String mapsLink;

    @Column(name = "maps_embed", length = 1500)
    private String mapsEmbed;

    /* ---- 3. Hours, slots and closed days ---- */
    @Column(name = "hours_text", length = 150)
    private String hours;

    @Column(name = "call_ahead", length = 150)
    private String callAhead;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "setting_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<OpeningHour> hoursByDay = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "website_setting_slots", joinColumns = @JoinColumn(name = "setting_id"))
    @OrderColumn(name = "sort_order")
    @Column(name = "slot_time", length = 20)
    private List<String> slots = new ArrayList<>();

    /** 0 = Sunday ... 6 = Saturday (the same numbers the CMS day checkboxes use). */
    @ElementCollection
    @CollectionTable(name = "website_setting_closed_days", joinColumns = @JoinColumn(name = "setting_id"))
    @OrderColumn(name = "sort_order")
    @Column(name = "day_index")
    private List<Integer> closedDays = new ArrayList<>();

    /* ---- 4. Social media ---- */
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "setting_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<SocialLink> social = new ArrayList<>();

    /* ---- 5. Navigation and footer links ---- */
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "setting_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<ServiceGroup> serviceGroups = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "setting_id", nullable = false)
    @OrderBy("sortOrder ASC")
    private List<MenuService> menuServices = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "website_setting_footer_services", joinColumns = @JoinColumn(name = "setting_id"))
    @OrderColumn(name = "sort_order")
    @Column(name = "service_slug", length = 120)
    private List<String> footerServices = new ArrayList<>();

    /* ---- 6. Default SEO ---- */
    @Column(name = "og_image", length = 500)
    private String ogImage;

    /* ---- bookkeeping ---- */
    /** DRAFT row only: true when the draft has changes that are not published yet. */
    @Column(name = "unpublished_changes", nullable = false)
    private boolean unpublishedChanges;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    /** PUBLISHED row: when it was last published. */
    @Column(name = "published_at")
    private Instant publishedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        if (updatedAt == null) updatedAt = createdAt;
    }

    /** Marks the draft as edited by this admin. */
    public void touch(Long adminId) {
        this.updatedAt = Instant.now();
        this.updatedBy = adminId;
        this.unpublishedChanges = true;
    }

    /** Copies every setting (not id, status or bookkeeping) from another row. Used for Publish and Discard changes. */
    public void copyContentFrom(WebsiteSetting s) {
        name = s.name; shortName = s.shortName; subtitle = s.subtitle; about = s.about; logo = s.logo; favicon = s.favicon;
        siteUrl = s.siteUrl; year = s.year;
        phone = s.phone; phoneDisplay = s.phoneDisplay; whatsapp = s.whatsapp; waText = s.waText; email = s.email;
        address = s.address; mapsLink = s.mapsLink; mapsEmbed = s.mapsEmbed;
        hours = s.hours; callAhead = s.callAhead; ogImage = s.ogImage;

        hoursByDay.clear();
        for (OpeningHour h : s.hoursByDay) hoursByDay.add(new OpeningHour(h.dayName, h.openTime, h.closeTime, h.closed, h.sortOrder));
        slots.clear();
        slots.addAll(s.slots);
        closedDays.clear();
        closedDays.addAll(s.closedDays);
        social.clear();
        for (SocialLink l : s.social) social.add(new SocialLink(l.label, l.url, l.sortOrder));
        serviceGroups.clear();
        for (ServiceGroup g : s.serviceGroups) {
            ServiceGroup copy = new ServiceGroup(g.title, g.sortOrder);
            for (ServiceGroupItem i : g.items) copy.items.add(new ServiceGroupItem(i.slug, i.label, i.sortOrder));
            serviceGroups.add(copy);
        }
        menuServices.clear();
        for (MenuService m : s.menuServices) menuServices.add(new MenuService(m.slug, m.label, m.sortOrder));
        footerServices.clear();
        footerServices.addAll(s.footerServices);
    }

    public Long getId() { return id; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getShortName() { return shortName; }
    public void setShortName(String shortName) { this.shortName = shortName; }
    public String getSubtitle() { return subtitle; }
    public void setSubtitle(String subtitle) { this.subtitle = subtitle; }
    public String getAbout() { return about; }
    public void setAbout(String about) { this.about = about; }
    public String getLogo() { return logo; }
    public void setLogo(String logo) { this.logo = logo; }
    public String getFavicon() { return favicon; }
    public void setFavicon(String favicon) { this.favicon = favicon; }
    public String getSiteUrl() { return siteUrl; }
    public void setSiteUrl(String siteUrl) { this.siteUrl = siteUrl; }
    public Integer getYear() { return year; }
    public void setYear(Integer year) { this.year = year; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getPhoneDisplay() { return phoneDisplay; }
    public void setPhoneDisplay(String phoneDisplay) { this.phoneDisplay = phoneDisplay; }
    public String getWhatsapp() { return whatsapp; }
    public void setWhatsapp(String whatsapp) { this.whatsapp = whatsapp; }
    public String getWaText() { return waText; }
    public void setWaText(String waText) { this.waText = waText; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getMapsLink() { return mapsLink; }
    public void setMapsLink(String mapsLink) { this.mapsLink = mapsLink; }
    public String getMapsEmbed() { return mapsEmbed; }
    public void setMapsEmbed(String mapsEmbed) { this.mapsEmbed = mapsEmbed; }
    public String getHours() { return hours; }
    public void setHours(String hours) { this.hours = hours; }
    public String getCallAhead() { return callAhead; }
    public void setCallAhead(String callAhead) { this.callAhead = callAhead; }
    public List<OpeningHour> getHoursByDay() { return hoursByDay; }
    public List<String> getSlots() { return slots; }
    public List<Integer> getClosedDays() { return closedDays; }
    public List<SocialLink> getSocial() { return social; }
    public List<ServiceGroup> getServiceGroups() { return serviceGroups; }
    public List<MenuService> getMenuServices() { return menuServices; }
    public List<String> getFooterServices() { return footerServices; }
    public String getOgImage() { return ogImage; }
    public void setOgImage(String ogImage) { this.ogImage = ogImage; }
    public boolean isUnpublishedChanges() { return unpublishedChanges; }
    public void setUnpublishedChanges(boolean unpublishedChanges) { this.unpublishedChanges = unpublishedChanges; }
    public Long getUpdatedBy() { return updatedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public void setPublishedAt(Instant publishedAt) { this.publishedAt = publishedAt; }

    /* ================= child entities ================= */

    /** One day of the week: opening time, closing time and whether the clinic is closed that day. */
    @Entity(name = "WebsiteOpeningHour")
    @Table(name = "website_setting_hours")
    public static class OpeningHour {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "day_name", nullable = false, length = 12)
        private String dayName;
        @Column(name = "open_time", length = 20)
        private String openTime;
        @Column(name = "close_time", length = 20)
        private String closeTime;
        @Column(nullable = false)
        private boolean closed;
        @Column(name = "sort_order", nullable = false)
        private int sortOrder;

        public OpeningHour() { }
        public OpeningHour(String dayName, String openTime, String closeTime, boolean closed, int sortOrder) {
            this.dayName = dayName; this.openTime = openTime; this.closeTime = closeTime; this.closed = closed; this.sortOrder = sortOrder;
        }
        public Long getId() { return id; }
        public String getDayName() { return dayName; }
        public void setDayName(String dayName) { this.dayName = dayName; }
        public String getOpenTime() { return openTime; }
        public void setOpenTime(String openTime) { this.openTime = openTime; }
        public String getCloseTime() { return closeTime; }
        public void setCloseTime(String closeTime) { this.closeTime = closeTime; }
        public boolean isClosed() { return closed; }
        public void setClosed(boolean closed) { this.closed = closed; }
        public int getSortOrder() { return sortOrder; }
        public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    }

    /** One social network and the link to the clinic's profile there. */
    @Entity(name = "WebsiteSocialLink")
    @Table(name = "website_setting_social")
    public static class SocialLink {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(nullable = false, length = 40)
        private String label;
        @Column(length = 500)
        private String url;
        @Column(name = "sort_order", nullable = false)
        private int sortOrder;

        public SocialLink() { }
        public SocialLink(String label, String url, int sortOrder) { this.label = label; this.url = url; this.sortOrder = sortOrder; }
        public Long getId() { return id; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public int getSortOrder() { return sortOrder; }
        public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    }

    /** A group of the header "Services" dropdown (a title and its service links). */
    @Entity(name = "WebsiteServiceGroup")
    @Table(name = "website_setting_service_groups")
    public static class ServiceGroup {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(nullable = false, length = 100)
        private String title;
        @Column(name = "sort_order", nullable = false)
        private int sortOrder;
        @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
        @JoinColumn(name = "group_id", nullable = false)
        @OrderBy("sortOrder ASC")
        private List<ServiceGroupItem> items = new ArrayList<>();

        public ServiceGroup() { }
        public ServiceGroup(String title, int sortOrder) { this.title = title; this.sortOrder = sortOrder; }
        public Long getId() { return id; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public int getSortOrder() { return sortOrder; }
        public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
        public List<ServiceGroupItem> getItems() { return items; }
    }

    /** One service link inside a dropdown group: the service slug and the label shown in the menu. */
    @Entity(name = "WebsiteServiceGroupItem")
    @Table(name = "website_setting_service_group_items")
    public static class ServiceGroupItem {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(nullable = false, length = 120)
        private String slug;
        @Column(nullable = false, length = 100)
        private String label;
        @Column(name = "sort_order", nullable = false)
        private int sortOrder;

        public ServiceGroupItem() { }
        public ServiceGroupItem(String slug, String label, int sortOrder) { this.slug = slug; this.label = label; this.sortOrder = sortOrder; }
        public Long getId() { return id; }
        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public int getSortOrder() { return sortOrder; }
        public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    }

    /** Short service name used in menus ("Piles (Haemorrhoids)" for the piles service). */
    @Entity(name = "WebsiteMenuService")
    @Table(name = "website_setting_menu_services")
    public static class MenuService {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(nullable = false, length = 120)
        private String slug;
        @Column(nullable = false, length = 100)
        private String label;
        @Column(name = "sort_order", nullable = false)
        private int sortOrder;

        public MenuService() { }
        public MenuService(String slug, String label, int sortOrder) { this.slug = slug; this.label = label; this.sortOrder = sortOrder; }
        public Long getId() { return id; }
        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public int getSortOrder() { return sortOrder; }
        public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    }

    /**
     * An image of the settings (logo, favicon, social sharing image). The file is kept here as a LONGBLOB, so nothing is written to the
     * uploads folder; the logo / favicon / og_image columns above hold only the URL /api/public/website-images/{key}. The key is random and
     * changes with every upload.
     */
    @Entity(name = "WebsiteImage")
    @Table(name = "website_images")
    public static class Image {

        @Id
        @Column(name = "image_key", length = 40, nullable = false)
        private String key;

        /** logo, favicon or ogImage. */
        @Column(length = 20, nullable = false)
        private String field;

        /** e.g. image/png */
        @Column(name = "content_type", length = 50, nullable = false)
        private String contentType;

        @Column(name = "image_data", columnDefinition = "LONGBLOB", nullable = false)
        private byte[] data;

        @Column(name = "created_at", nullable = false)
        private Instant createdAt = Instant.now();

        public Image() { }

        public Image(String key, String field, String contentType, byte[] data) {
            this.key = key;
            this.field = field;
            this.contentType = contentType;
            this.data = data;
        }

        public String getKey() { return key; }
        public String getField() { return field; }
        public String getContentType() { return contentType; }
        public byte[] getData() { return data; }
        public Instant getCreatedAt() { return createdAt; }
    }
}