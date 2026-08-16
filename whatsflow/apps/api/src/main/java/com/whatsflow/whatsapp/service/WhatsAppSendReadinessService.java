package com.whatsflow.whatsapp.service;

import com.whatsflow.config.WhatsAppProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class WhatsAppSendReadinessService {

    private final WhatsAppProperties whatsApp;

    public WhatsAppSendReadinessService(WhatsAppProperties whatsApp) {
        this.whatsApp = whatsApp;
    }

    public Map<String, Object> readiness() {
        String provider = whatsApp.getProvider() == null ? "mock" : whatsApp.getProvider().toLowerCase();
        boolean meta = "meta".equals(provider);
        boolean tokenOk = StringUtils.hasText(whatsApp.getAccessToken());
        boolean phoneIdOk = StringUtils.hasText(whatsApp.getPhoneNumberId());
        boolean canDeliverToPhone = meta && tokenOk && phoneIdOk;

        List<String> blockers = new ArrayList<>();
        if (!meta) {
            blockers.add("WHATSFLOW_WHATSAPP_PROVIDER=mock — messages are SIMULATED only, nothing reaches WhatsApp on the phone");
        }
        if (meta && !tokenOk) {
            blockers.add("WHATSAPP_TOKEN (or WHATSAPP_ACCESS_TOKEN) is not set");
        }
        if (meta && !phoneIdOk) {
            blockers.add("WHATSAPP_PHONE_NUMBER_ID is not set");
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", provider);
        out.put("canDeliverToPhone", canDeliverToPhone);
        out.put("tokenConfigured", tokenOk);
        out.put("phoneNumberIdConfigured", phoneIdOk);
        out.put("blockers", blockers);
        out.put("harishMobile", "917506426501");
        if (!canDeliverToPhone) {
            out.put("fix", List.of(
                    "Stop the API (Ctrl+C in the backend terminal)",
                    "$env:WHATSAPP_PROVIDER_MODE='META'",
                    "$env:WHATSFLOW_WHATSAPP_PROVIDER='meta'",
                    "$env:WHATSAPP_TOKEN='your-meta-token'",
                    "$env:WHATSAPP_PHONE_NUMBER_ID='your-phone-number-id'",
                    "$env:DEMO_MODE='true'",
                    "mvn spring-boot:run \"-Dspring-boot.run.profiles=local\" \"-DskipTests\"",
                    "Then: Demo Control → SEND DEMO PROMO (Harish) or POST /v1/demo/whatsapp/send-harish"
            ));
        }
        return out;
    }

    public void assertCanDeliverToPhone(boolean confirmReal) {
        Map<String, Object> r = readiness();
        if (!confirmReal) {
            return;
        }
        if (Boolean.TRUE.equals(r.get("canDeliverToPhone"))) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<String> blockers = (List<String>) r.get("blockers");
        String msg = blockers == null || blockers.isEmpty()
                ? "Cannot send real WhatsApp — Meta not configured"
                : String.join("; ", blockers);
        throw new com.whatsflow.exception.BusinessException(
                com.whatsflow.exception.ErrorCode.BUSINESS_RULE, msg);
    }
}
