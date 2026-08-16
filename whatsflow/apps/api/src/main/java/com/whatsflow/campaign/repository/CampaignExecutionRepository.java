package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignExecutionRepository extends JpaRepository<CampaignExecution, UUID> {
    Optional<CampaignExecution> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignExecution> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    Optional<CampaignExecution> findByTenantIdAndIdempotencyKeyAndDeletedFalse(UUID tenantId, String idempotencyKey);
}
