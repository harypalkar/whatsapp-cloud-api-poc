package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignVersionRepository extends JpaRepository<CampaignVersion, UUID> {
    List<CampaignVersion> findByTenantIdAndCampaignIdAndDeletedFalseOrderByVersionNoDesc(UUID tenantId, UUID campaignId);

    Optional<CampaignVersion> findFirstByTenantIdAndCampaignIdAndStatusAndDeletedFalseOrderByVersionNoDesc(
            UUID tenantId, UUID campaignId, String status);

    Optional<CampaignVersion> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
}
