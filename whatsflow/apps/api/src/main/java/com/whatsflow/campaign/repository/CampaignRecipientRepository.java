package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignRecipient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignRecipientRepository extends JpaRepository<CampaignRecipient, UUID> {
    Optional<CampaignRecipient> findByTenantIdAndWaMessageIdAndDeletedFalse(UUID tenantId, String waMessageId);
    List<CampaignRecipient> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    Optional<CampaignRecipient> findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID customerId);
    List<CampaignRecipient> findByTenantIdAndCampaignIdAndStatusAndDeletedFalse(
            UUID tenantId, UUID campaignId, String status);
    List<CampaignRecipient> findByTenantIdAndCampaignIdAndStatusInAndDeletedFalse(
            UUID tenantId, UUID campaignId, List<String> statuses);
    long countByTenantIdAndCampaignIdAndStatusAndDeletedFalse(
            UUID tenantId, UUID campaignId, String status);
    Page<CampaignRecipient> findByTenantIdAndExecutionIdAndStatusAndDeletedFalse(
            UUID tenantId, UUID executionId, String status, Pageable pageable);
    Optional<CampaignRecipient> findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(
            UUID tenantId, UUID campaignId, UUID customerId);
}
