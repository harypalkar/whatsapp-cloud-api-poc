package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignVariant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignVariantRepository extends JpaRepository<CampaignVariant, UUID> {
    Optional<CampaignVariant> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignVariant> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    Optional<CampaignVariant> findByTenantIdAndCampaignIdAndCodeAndDeletedFalse(
            UUID tenantId, UUID campaignId, String code);
}
