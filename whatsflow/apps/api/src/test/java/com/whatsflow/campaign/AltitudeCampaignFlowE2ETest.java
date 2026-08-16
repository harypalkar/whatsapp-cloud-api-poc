package com.whatsflow.campaign;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignState;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.repository.CampaignStateRepository;
import com.whatsflow.campaign.service.CampaignFlowEngine;
import com.whatsflow.campaign.service.CampaignService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AltitudeCampaignFlowE2ETest extends CampaignCamTestBase {

    @Autowired CampaignService campaignService;
    @Autowired CampaignFlowEngine flowEngine;
    @Autowired CampaignStateRepository states;

    @Test
    void strengthEnergyFocusPaths_withMockProvider() {
        Map<String, Object> flow = Map.of(
                "entryNode", "ENTRY_001",
                "nodes", List.of(
                        Map.of("id", "ENTRY_001", "type", "MESSAGE", "body", "Choose", "nextNode", "ENTRY_WAIT"),
                        Map.of("id", "ENTRY_WAIT", "type", "WAIT_FOR_REPLY", "body", "wait", "options", List.of(
                                Map.of("id", "s", "title", "Strength", "nextNode", "S1",
                                        "interest", "STRENGTH", "productInterest", "MOUNTAIN_FORGE"),
                                Map.of("id", "e", "title", "Energy", "nextNode", "E1",
                                        "interest", "ENERGY", "productInterest", "MOUNTAIN_BLOOD"),
                                Map.of("id", "f", "title", "Focus", "nextNode", "F1",
                                        "interest", "FOCUS", "productInterest", "BOARDROOM_BLACK")
                        )),
                        Map.of("id", "S1", "type", "CTA", "body", "Forge", "url", "https://x/forge", "nextNode", "END_S"),
                        Map.of("id", "E1", "type", "CTA", "body", "Blood", "url", "https://x/blood", "nextNode", "END_E"),
                        Map.of("id", "F1", "type", "CTA", "body", "Board", "url", "https://x/board", "nextNode", "END_F"),
                        Map.of("id", "END_S", "type", "END", "body", "done"),
                        Map.of("id", "END_E", "type", "END", "body", "done"),
                        Map.of("id", "END_F", "type", "END", "body", "done")
                )
        );

        Map<String, Object> validation = flowEngine.validateFlow(flow);
        assertTrue((Boolean) validation.get("valid"), String.valueOf(validation.get("errors")));

        Campaign flowCampaign = campaignService.create(new CampaignRequest(
                "Altitude Higher Level E2E", "altitude_welcome_promo", "en", "WELCOME20"));
        flowEngine.saveFlow(flowCampaign.getId(), flow);
        flowEngine.publish(flowCampaign.getId());

        Map<String, Object> start = flowEngine.start(flowCampaign.getId(),
                List.of(c1.getId(), c2.getId(), c3.getId()), "e2e-altitude-1", true);
        flowEngine.processQueuedFlowStates(50);
        assertEquals(3, start.get("started"));

        Map<String, Object> ra = flowEngine.simulateReply(flowCampaign.getId(), c1.getId(), "Strength");
        assertEquals("COMPLETED", ra.get("state"));
        assertEquals("STRENGTH", ra.get("interest"));
        assertEquals("MOUNTAIN_FORGE", ra.get("productInterest"));

        Map<String, Object> rb = flowEngine.simulateReply(flowCampaign.getId(), c2.getId(), "Energy");
        assertEquals("COMPLETED", rb.get("state"));
        assertEquals("MOUNTAIN_BLOOD", rb.get("productInterest"));

        Map<String, Object> rc = flowEngine.simulateReply(flowCampaign.getId(), c3.getId(), "Focus");
        assertEquals("COMPLETED", rc.get("state"));
        assertEquals("BOARDROOM_BLACK", rc.get("productInterest"));

        Map<String, Object> analytics = flowEngine.flowAnalytics(flowCampaign.getId());
        assertEquals(3L, ((Number) analytics.get("completed")).longValue());
        assertEquals(1L, ((Number) analytics.get("strength")).longValue());
        assertEquals(1L, ((Number) analytics.get("energy")).longValue());
        assertEquals(1L, ((Number) analytics.get("focus")).longValue());

        List<CampaignState> all = states.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, flowCampaign.getId());
        assertEquals(3, all.size());
    }
}
