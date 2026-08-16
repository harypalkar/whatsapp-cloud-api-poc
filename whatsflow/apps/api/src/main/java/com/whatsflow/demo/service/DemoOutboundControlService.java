package com.whatsflow.demo.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignState;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.campaign.repository.CampaignStateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DemoOutboundControlService {

    private final CampaignRepository campaigns;
    private final CampaignStateRepository states;

    public DemoOutboundControlService(CampaignRepository campaigns, CampaignStateRepository states) {
        this.campaigns = campaigns;
        this.states = states;
    }

    @Transactional
    public Map<String, Object> stopAllOutbound(UUID tenantId) {
        int campaignsPaused = 0;
        for (Campaign campaign : campaigns.findByTenantIdAndStatusAndDeletedFalse(tenantId, "RUNNING")) {
            campaign.setStatus("PAUSED");
            campaigns.save(campaign);
            campaignsPaused++;
        }

        int statesPaused = 0;
        for (String state : List.of("QUEUED", "RUNNING", "WAITING_FOR_REPLY")) {
            List<CampaignState> list = states.findByTenantIdAndStateAndDeletedFalse(tenantId, state);
            for (CampaignState cs : list) {
                cs.setState("PAUSED");
                cs.setLastActivityAt(Instant.now());
                states.save(cs);
                statesPaused++;
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "STOPPED");
        out.put("campaignsPaused", campaignsPaused);
        out.put("statesPaused", statesPaused);
        out.put("message", "Outbound paused — use Demo Control buttons to send manually.");
        return out;
    }
}
