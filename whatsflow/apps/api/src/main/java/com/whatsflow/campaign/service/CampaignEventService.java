package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.CampaignEvent;
import com.whatsflow.campaign.repository.CampaignEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class CampaignEventService {
    private final CampaignEventRepository events;

    public CampaignEventService(CampaignEventRepository events) {
        this.events = events;
    }

    @Transactional
    public CampaignEvent record(UUID tenantId, UUID campaignId, UUID recipientId, String type, String metadataJson) {
        CampaignEvent e = new CampaignEvent();
        e.setTenantId(tenantId);
        e.setCampaignId(campaignId);
        e.setCampaignRecipientId(recipientId);
        e.setEventType(type);
        e.setEventTime(Instant.now());
        e.setMetadataJson(metadataJson);
        return events.save(e);
    }

    @Transactional(readOnly = true)
    public List<CampaignEvent> list(UUID tenantId, UUID campaignId) {
        return events.findByTenantIdAndCampaignIdAndDeletedFalseOrderByEventTimeDesc(tenantId, campaignId);
    }
}
