package com.dishaclinic.dto.request;

import java.util.List;

/**
 * One request body for Website Settings. The field names are exactly the ones the CMS uses (name, short, subtitle, about, logo, favicon,
 * siteUrl, year, phone, phoneDisplay, whatsapp, waText, email, address, mapsLink, mapsEmbed, hours, callAhead, hoursByDay, slots,
 * closedDays, social, serviceGroups, menuServices, footerServices, ogImage).
 * A field that is missing (null) is left unchanged, so the same body works for "update everything" and for "update one section".
 * A list that is sent (even an empty one) REPLACES the saved list.
 * "year" is a String on purpose: the CMS sends it either as 2026 or as "2026".
 */
public class WebsiteSettingRequest {

    // 1. Clinic identity
    private String name;
    private String shortName;
    private String subtitle;
    private String about;
    private String logo;
    private String favicon;
    private String siteUrl;
    private String year;

    // 2. Contact details
    private String phone;
    private String phoneDisplay;
    private String whatsapp;
    private String waText;
    private String email;
    private String address;
    private String mapsLink;
    private String mapsEmbed;

    // 3. Hours, slots and closed days
    private String hours;
    private String callAhead;
    private List<HourItem> hoursByDay;
    private List<String> slots;
    private List<Integer> closedDays;

    // 4. Social media
    private List<SocialItem> social;

    // 5. Navigation and footer links
    private List<GroupItem> serviceGroups;
    private List<ServiceItem> menuServices;
    private List<String> footerServices;

    // 6. Default SEO
    private String ogImage;

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    /** JSON name is "short" (the CMS field name). */
    public String getShort() { return shortName; }
    public void setShort(String shortName) { this.shortName = shortName; }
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
    public String getYear() { return year; }
    public void setYear(String year) { this.year = year; }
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
    public List<HourItem> getHoursByDay() { return hoursByDay; }
    public void setHoursByDay(List<HourItem> hoursByDay) { this.hoursByDay = hoursByDay; }
    public List<String> getSlots() { return slots; }
    public void setSlots(List<String> slots) { this.slots = slots; }
    public List<Integer> getClosedDays() { return closedDays; }
    public void setClosedDays(List<Integer> closedDays) { this.closedDays = closedDays; }
    public List<SocialItem> getSocial() { return social; }
    public void setSocial(List<SocialItem> social) { this.social = social; }
    public List<GroupItem> getServiceGroups() { return serviceGroups; }
    public void setServiceGroups(List<GroupItem> serviceGroups) { this.serviceGroups = serviceGroups; }
    public List<ServiceItem> getMenuServices() { return menuServices; }
    public void setMenuServices(List<ServiceItem> menuServices) { this.menuServices = menuServices; }
    public List<String> getFooterServices() { return footerServices; }
    public void setFooterServices(List<String> footerServices) { this.footerServices = footerServices; }
    public String getOgImage() { return ogImage; }
    public void setOgImage(String ogImage) { this.ogImage = ogImage; }

    /* ================= nested request items ================= */

    /** One day of "hoursByDay": { "day": "Monday", "open": "10:00 AM", "close": "9:00 PM", "closed": false }. */
    public static class HourItem {
        private String day;
        private String open;
        private String close;
        private Boolean closed;

        public String getDay() { return day; }
        public void setDay(String day) { this.day = day; }
        public String getOpen() { return open; }
        public void setOpen(String open) { this.open = open; }
        public String getClose() { return close; }
        public void setClose(String close) { this.close = close; }
        public Boolean getClosed() { return closed; }
        public void setClosed(Boolean closed) { this.closed = closed; }
    }

    /** One social link: { "label": "Instagram", "url": "https://instagram.com/..." }. */
    public static class SocialItem {
        private String label;
        private String url;

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
    }

    /** A service link: { "slug": "fistula-treatment", "label": "Anal Fistula Treatment" } (used in groups and in menuServices). */
    public static class ServiceItem {
        private String slug;
        private String label;

        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
    }

    /** A dropdown group: { "title": "Anorectal Surgeries", "items": [ { "slug": "...", "label": "..." } ] }. */
    public static class GroupItem {
        private String title;
        private List<ServiceItem> items;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public List<ServiceItem> getItems() { return items; }
        public void setItems(List<ServiceItem> items) { this.items = items; }
    }
}