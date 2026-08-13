package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignRecipient;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignRecipientRepository extends JpaRepository<CampaignRecipient, UUID> {
    Optional<CampaignRecipient> findByTenantIdAndWaMessageIdAndDeletedFalse(UUID tenantId, String waMessageId);
    List<CampaignRecipient> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    Optional<CampaignRecipient> findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(
            UUID tenantId, UUID customerId);
}
