package com.dishaclinic.dto.request;

import java.util.LinkedHashMap;
import java.util.Map;

/** One Page SEO record sent by the admin panel. Field checks (length, URL, robots) stay in SeoServiceImpl. */
public record SeoPageRequest(String key, String label, String file, String title, String desc, String robots,
                             String canonical, String ogTitle, String ogDesc, String ogImage, String ogUrl, String status) {

    /** Only the fields that were sent, so a partial update keeps the others. */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        put(map, "key", key);
        put(map, "label", label);
        put(map, "file", file);
        put(map, "title", title);
        put(map, "desc", desc);
        put(map, "robots", robots);
        put(map, "canonical", canonical);
        put(map, "ogTitle", ogTitle);
        put(map, "ogDesc", ogDesc);
        put(map, "ogImage", ogImage);
        put(map, "ogUrl", ogUrl);
        put(map, "status", status);
        return map;
    }

    private static void put(Map<String, Object> map, String name, String value) {
        if (value != null) map.put(name, value);
    }
}
