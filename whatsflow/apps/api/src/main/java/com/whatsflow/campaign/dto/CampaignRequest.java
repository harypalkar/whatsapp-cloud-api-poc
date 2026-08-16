package com.whatsflow.campaign.dto;

import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CampaignRequest(
        @NotBlank String name,
        String description,
        String objective,
        String channel,
        String senderPhoneNumberId,
        UUID templateId,
        String templateName,
        String language,
        String promoCode,
        String scheduleType,
        Instant scheduledAt,
        String timezone,
        String recurrenceType,
        String recurringCron,
        Instant startDate,
        Instant endDate,
        BigDecimal budget,
        String trackingParamsJson,
        Boolean approvalRequired,
        UUID segmentId,
        List<UUID> audienceCustomerIds,
        Integer followUpWaitMinutes
) {
    /** Backward-compatible compact constructor used by existing callers/tests. */
    public CampaignRequest(String name, String templateName, String language, String promoCode) {
        this(name, null, null, "WHATSAPP", null, null, templateName, language, promoCode,
                "IMMEDIATE", null, "Asia/Kolkata", null, null, null, null, null, null, false,
                null, null, null);
    }
}
