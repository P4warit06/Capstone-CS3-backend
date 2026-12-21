package com.example.demo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * SCRUM-297: ค่า Typhoon API — อ่านจาก env เท่านั้น (TYPHOON_API_KEY / TYPHOON_MODEL / TYPHOON_BASE_URL)
 * ห้าม commit key จริง และห้าม log apiKey
 */
@ConfigurationProperties(prefix = "typhoon")
public record TyphoonProperties(String apiKey, String model, String baseUrl) {

    public static final String DEFAULT_BASE_URL = "https://api.opentyphoon.ai/v1";

    public TyphoonProperties {
        apiKey = blankToNull(apiKey);
        model = blankToNull(model);
        baseUrl = blankToNull(baseUrl) == null ? DEFAULT_BASE_URL : baseUrl.trim();
    }

    /** ไม่มี key หรือ model → scanner ตอบ error (fail closed) แต่แอปยัง start ได้ */
    public boolean isConfigured() {
        return apiKey != null && model != null;
    }

    // กัน key หลุดเวลามีคน log ทั้ง object
    @Override
    public String toString() {
        return "TyphoonProperties[apiKey=" + (apiKey == null ? "<missing>" : "***")
                + ", model=" + model + ", baseUrl=" + baseUrl + "]";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
