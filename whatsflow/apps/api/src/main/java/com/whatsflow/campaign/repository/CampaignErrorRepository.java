package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignError;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignErrorRepository extends JpaRepository<CampaignError, UUID> {
    Optional<CampaignError> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignError> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    List<CampaignError> findByTenantIdAndCampaignRecipientIdAndDeletedFalse(UUID tenantId, UUID campaignRecipientId);
}
