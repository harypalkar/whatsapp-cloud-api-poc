package com.whatsflow.campaign.repository;

import com.whatsflow.campaign.domain.CampaignEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignEventRepository extends JpaRepository<CampaignEvent, UUID> {
    Optional<CampaignEvent> findByIdAndTenantIdAndDeletedFalse(UUID id, UUID tenantId);
    List<CampaignEvent> findByTenantIdAndCampaignIdAndDeletedFalse(UUID tenantId, UUID campaignId);
    List<CampaignEvent> findByTenantIdAndCampaignIdAndDeletedFalseOrderByEventTimeDesc(UUID tenantId, UUID campaignId);
    List<CampaignEvent> findByTenantIdAndCampaignIdAndEventTypeAndDeletedFalse(
            UUID tenantId, UUID campaignId, String eventType);
}
