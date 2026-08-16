package com.whatsflow.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Locale;

@Getter
@Setter
@ConfigurationProperties(prefix = "whatsapp")
public class WhatsAppProperties {

    /** mock | meta — also accepts WHATSAPP_PROVIDER_MODE=MOCK|META via application.yml */
    private String provider = "mock";
    private String accessToken = "";
    private String phoneNumberId = "";
    private String businessAccountId = "";
    private String verifyToken = "AltitudeLabs@2026";
    private String apiVersion = "v23.0";
    private String graphBaseUrl = "https://graph.facebook.com";
    private int webhookVerifyTimeoutSeconds = 30;

    @PostConstruct
    void normalize() {
        if (provider == null || provider.isBlank()) {
            provider = "mock";
            return;
        }
        String v = provider.trim().toLowerCase(Locale.ROOT);
        provider = ("meta".equals(v) || "real".equals(v)) ? "meta" : "mock";
    }
}
