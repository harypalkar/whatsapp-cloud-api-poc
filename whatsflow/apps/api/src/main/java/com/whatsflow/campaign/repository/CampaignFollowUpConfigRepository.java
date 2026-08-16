package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignFollowUpConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignFollowUpConfigRepository extends JpaRepository<CampaignFollowUpConfig, UUID> {
    Optional<CampaignFollowUpConfig> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignFollowUpConfig> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    Optional<CampaignFollowUpConfig> findByTenantIdAndCampaignIdAndEnabledTrueAndDeletedFalse(
            UUID tenantId, UUID campaignId);
}
