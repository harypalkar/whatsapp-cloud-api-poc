package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignAudience;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignAudienceRepository extends JpaRepository<CampaignAudience, UUID> {
    Optional<CampaignAudience> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignAudience> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
}
