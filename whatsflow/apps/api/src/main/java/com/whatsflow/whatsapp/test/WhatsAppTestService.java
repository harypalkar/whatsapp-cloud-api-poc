package com.whatsflow.whatsapp.test;

import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.whatsapp.spi.WhatsAppProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Thin WhatsApp integration for Relayvo feature testing.
 * Uses Relayvo's existing {@link WhatsAppProvider} SPI only — does not import or call the POC app.
 */
@Service
public class WhatsAppTestService {
    private static final Logger log = LoggerFactory.getLogger(WhatsAppTestService.class);

    private final WhatsAppProvider provider;
    private final WhatsAppProperties whatsApp;
    private final DemoProperties demo;

    @Value("${whatsflow.whatsapp-test.enabled:false}")
    private boolean testEnabled;

    public WhatsAppTestService(WhatsAppProvider provider, WhatsAppProperties whatsApp, DemoProperties demo) {
        this.provider = provider;
        this.whatsApp = whatsApp;
        this.demo = demo;
    }

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("testModule", "relayvo-whatsapp-test");
        m.put("enabled", isAllowed());
        m.put("provider", provider.id());
        m.put("apiVersion", whatsApp.getApiVersion());
        m.put("phoneNumberIdConfigured", StringUtils.hasText(whatsApp.getPhoneNumberId()));
        m.put("accessTokenConfigured", StringUtils.hasText(whatsApp.getAccessToken()));
        m.put("businessAccountIdConfigured", StringUtils.hasText(whatsApp.getBusinessAccountId()));
        m.put("verifyTokenConfigured", StringUtils.hasText(whatsApp.getVerifyToken()));
        m.put("demoMode", demo.isEnabled());
        m.put("webhookPaths", List.of(
                "/webhook/whatsapp",
                "/api/v1/webhooks/whatsapp",
                "/api/v1/webhooks/meta/whatsapp"));
        return m;
    }

    public Map<String, Object> sendTemplate(WhatsAppTestTemplateRequest req) {
        assertAllowed();
        String to = normalize(req.toMobile());
        assertSafeRecipient(to);
        String lang = StringUtils.hasText(req.language()) ? req.language() : "en";
        List<String> params = req.bodyParams() == null ? List.of() : req.bodyParams();

        log.info("WhatsApp test template send provider={} to=***{} template={}",
                provider.id(), mask(to), req.templateName());

        Map<String, Object> meta = provider.sendTemplate(
                whatsApp.getPhoneNumberId(),
                whatsApp.getAccessToken(),
                to,
                req.templateName(),
                lang,
                params);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SENT");
        out.put("provider", provider.id());
        out.put("to", mask(to));
        out.put("templateName", req.templateName());
        out.put("metaMessageId", extractId(meta));
        out.put("raw", sanitize(meta));
        return out;
    }

    public Map<String, Object> sendText(WhatsAppTestTextRequest req) {
        assertAllowed();
        String to = normalize(req.toMobile());
        assertSafeRecipient(to);

        log.info("WhatsApp test text send provider={} to=***{}", provider.id(), mask(to));

        Map<String, Object> meta = provider.sendText(
                whatsApp.getPhoneNumberId(),
                whatsApp.getAccessToken(),
                to,
                req.body());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "SENT");
        out.put("provider", provider.id());
        out.put("to", mask(to));
        out.put("metaMessageId", extractId(meta));
        out.put("raw", sanitize(meta));
        return out;
    }

    private boolean isAllowed() {
        return testEnabled || demo.isEnabled() || "mock".equalsIgnoreCase(provider.id());
    }

    private void assertAllowed() {
        if (!isAllowed()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "WhatsApp test module disabled. Set whatsflow.whatsapp-test.enabled=true or DEMO_MODE=true, or use whatsapp.provider=mock");
        }
        if ("meta".equalsIgnoreCase(provider.id())
                && (!StringUtils.hasText(whatsApp.getPhoneNumberId()) || !StringUtils.hasText(whatsApp.getAccessToken()))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Meta provider requires WHATSAPP_PHONE_NUMBER_ID and WHATSAPP_TOKEN");
        }
    }

    /** In DEMO_MODE, only allow DEMO_CUSTOMER_1/2/3 (when configured). */
    private void assertSafeRecipient(String toDigits) {
        if (!demo.isEnabled()) {
            return;
        }
        List<String> allowed = new ArrayList<>();
        if (StringUtils.hasText(demo.resolveCustomer1())) allowed.add(normalize(demo.resolveCustomer1()));
        if (StringUtils.hasText(demo.resolveCustomer2())) allowed.add(normalize(demo.resolveCustomer2()));
        if (StringUtils.hasText(demo.resolveCustomer3())) allowed.add(normalize(demo.resolveCustomer3()));
        if (allowed.isEmpty()) {
            return;
        }
        if (!allowed.contains(toDigits)) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Demo mode: send only to DEMO_CUSTOMER_1/2/3 configured numbers");
        }
    }

    private String normalize(String mobile) {
        String d = mobile == null ? "" : mobile.replaceAll("\\D", "");
        if (d.length() == 10) d = "91" + d;
        return d;
    }

    private String mask(String digits) {
        if (digits == null || digits.length() < 4) return "****";
        return digits.substring(digits.length() - 4);
    }

    @SuppressWarnings("unchecked")
    private String extractId(Map<String, Object> meta) {
        if (meta == null) return null;
        Object messagesObj = meta.get("messages");
        if (messagesObj instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> m) {
            return Objects.toString(m.get("id"), null);
        }
        return null;
    }

    private Map<String, Object> sanitize(Map<String, Object> meta) {
        if (meta == null) return Map.of();
        Map<String, Object> copy = new LinkedHashMap<>(meta);
        copy.remove("access_token");
        copy.remove("token");
        return copy;
    }
}
