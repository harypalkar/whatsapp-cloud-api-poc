package com.example.whatsapp.service;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.exception.WhatsAppApiException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

/**
 * Meta is the delivery authority. 131049 is never retried and never reclassified as Utility.
 */
@Component
@RequiredArgsConstructor
public class MetaDeliveryExceptionHandler {

    public static final String CODE_131049 = "131049";
    private static final Set<String> NO_RETRY_CODES = Set.of(CODE_131049, "131048", "131047");
    private static final Set<Integer> TRANSIENT_HTTP = Set.of(429, 500, 502, 503, 504);

    private final ObjectMapper objectMapper;

    public WhatsAppApiException wrap(String responseBody, int httpStatus) {
        String code = extractErrorCode(responseBody);
        boolean retryable = isRetryable(code, httpStatus);
        return new WhatsAppApiException(responseBody, httpStatus, code, retryable);
    }

    public boolean is131049(String code) {
        return CODE_131049.equals(normalizeCode(code));
    }

    public boolean isNoRetry(String code) {
        return NO_RETRY_CODES.contains(normalizeCode(code));
    }

    public boolean isRetryable(String code, int httpStatus) {
        if (isNoRetry(code)) {
            return false;
        }
        return TRANSIENT_HTTP.contains(httpStatus);
    }

    public void applyFailedDelivery(Customer customer, String code, String message) {
        if (customer == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        customer.setLastMarketingFailedAt(now);
        customer.setLastMarketingErrorCode(normalizeCode(code));
        customer.setLastDeliveryStatus("failed");
        if (is131049(code)) {
            customer.setMarketingEligibility(MarketingEligibility.TEMPORARILY_BLOCKED);
            customer.setLastRestrictedAt(now);
            customer.setLastRestrictedReason("Meta 131049 – healthy ecosystem engagement");
        }
    }

    public String extractErrorCode(String body) {
        if (!StringUtils.hasText(body)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode code = root.path("error").path("code");
            if (!code.isMissingNode() && !code.isNull()) {
                return code.asText();
            }
            if (root.has("code")) {
                return root.get("code").asText();
            }
        } catch (Exception ignored) {
            if (body.contains(CODE_131049)) {
                return CODE_131049;
            }
        }
        return null;
    }

    public String extractErrorMessage(Object errors) {
        return errors == null ? null : String.valueOf(errors);
    }

    private static String normalizeCode(String code) {
        return code == null ? null : code.replaceAll("\\D", "");
    }
}
