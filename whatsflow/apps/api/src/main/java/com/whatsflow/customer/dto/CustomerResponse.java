package com.whatsflow.customer.dto;


import java.time.Instant;
import java.util.UUID;
public record CustomerResponse(
        UUID id,
        String mobileE164,
        String name,
        String email,
        boolean optedIn,
        boolean blacklisted,
        String attributesJson,
        String marketingEligibility,
        Instant lastEngagementAt,
        Instant lastMarketingSentAt,
        Instant lastMarketingReplyAt,
        int marketing131049Count,
        Instant lastRestrictedAt,
        String lastRestrictedErrorCode
) {}
