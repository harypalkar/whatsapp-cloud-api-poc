package com.whatsflow.campaign.dto;

import java.util.List;
import java.util.Map;

/**
 * Portable JSON campaign form — feed into DB, then validate / launch for many recipients.
 * formVersion 2.0+ may include {@code flow} (node graph) instead of template blast.
 */
public record CampaignForm(
        String formVersion,
        CampaignSpec campaign,
        List<RecipientSpec> recipients,
        LaunchSpec launch,
        Map<String, Object> flow
) {
    public CampaignForm(String formVersion, CampaignSpec campaign, List<RecipientSpec> recipients, LaunchSpec launch) {
        this(formVersion, campaign, recipients, launch, null);
    }

    public record CampaignSpec(
            String name,
            String description,
            String objective,
            String channel,
            String templateName,
            String language,
            String promoCode,
            String scheduleType,
            Boolean approvalRequired,
            List<String> templateBodyParameters,
            Map<String, Object> tracking
    ) {}

    public record RecipientSpec(
            String name,
            String mobile,
            String email,
            Map<String, String> attributes
    ) {}

    public record LaunchSpec(
            Boolean autoLaunch,
            Boolean excludeOptOut,
            Boolean excludeBlacklist,
            String idempotencyKey,
            Boolean sync,
            Boolean confirmReal
    ) {
        public LaunchSpec(Boolean autoLaunch, Boolean excludeOptOut, Boolean excludeBlacklist,
                          String idempotencyKey, Boolean sync) {
            this(autoLaunch, excludeOptOut, excludeBlacklist, idempotencyKey, sync, false);
        }

        public boolean autoLaunchOrFalse() {
            return Boolean.TRUE.equals(autoLaunch);
        }

        public boolean syncOrFalse() {
            return Boolean.TRUE.equals(sync);
        }

        public boolean confirmRealOrFalse() {
            return Boolean.TRUE.equals(confirmReal);
        }
    }
}
