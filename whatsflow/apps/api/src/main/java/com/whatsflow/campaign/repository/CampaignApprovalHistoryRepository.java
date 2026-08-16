package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignApprovalHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignApprovalHistoryRepository extends JpaRepository<CampaignApprovalHistory, UUID> {
    Optional<CampaignApprovalHistory> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignApprovalHistory> findByTenantIdAndCampaignIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID campaignId);
    List<CampaignApprovalHistory> findByTenantIdAndApprovalIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID approvalId);
}
