package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignApproval;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignApprovalRepository extends JpaRepository<CampaignApproval, UUID> {
    Optional<CampaignApproval> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignApproval> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    Optional<CampaignApproval> findFirstByTenantIdAndCampaignIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID campaignId);
}
