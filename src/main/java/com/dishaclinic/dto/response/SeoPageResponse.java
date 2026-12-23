package com.dishaclinic.dto.response;

import java.util.Map;

/** Published SEO of one page, as the public website reads it. */
public record SeoPageResponse(String key, String title, String desc, String robots, String canonical,
                              String ogTitle, String ogDesc, String ogImage, String ogUrl) {

    public static SeoPageResponse from(Map<String, Object> page) {
        return new SeoPageResponse(text(page, "key"), text(page, "title"), text(page, "desc"), text(page, "robots"),
                text(page, "canonical"), text(page, "ogTitle"), text(page, "ogDesc"), text(page, "ogImage"), text(page, "ogUrl"));
    }

    private static String text(Map<String, Object> page, String name) {
        Object value = page.get(name);
        return value == null ? "" : value.toString();
    }
}
