package com.whatsflow.campaign.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record CampaignAnalyticsDto(
        UUID campaignId,
        int totalAudience,
        int eligible,
        int queued,
        int sent,
        int delivered,
        int read,
        int failed,
        int replies,
        int interested,
        int leads,
        int qualifiedLeads,
        int conversions,
        BigDecimal revenue,
        BigDecimal cost,
        double deliveryRate,
        double readRate,
        double replyRate,
        double leadRate,
        double conversionRate,
        double roi
) {}
