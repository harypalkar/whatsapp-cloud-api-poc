package com.whatsflow.campaign;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignState;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.repository.CampaignEventRepository;
import com.whatsflow.campaign.repository.CampaignStateRepository;
import com.whatsflow.campaign.service.CampaignFlowEngine;
import com.whatsflow.campaign.service.CampaignService;
import com.whatsflow.message.repository.MessageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * End-to-end flow test using the Altitude Higher Level JSON graph (classpath).
 */
class AltitudeCampaignE2ETest extends CampaignCamTestBase {

    @Autowired CampaignService campaignService;
    @Autowired CampaignFlowEngine flowEngine;
    @Autowired CampaignStateRepository states;
    @Autowired CampaignEventRepository events;
    @Autowired MessageRepository messages;
    @Autowired ObjectMapper mapper;

    @Test
    void altitudeHigherLevel_strengthEnergyFocus_completed() throws Exception {
        String json = new String(
                new ClassPathResource("altitude-higher-level.flow.json").getInputStream().readAllBytes(),
                StandardCharsets.UTF_8);
        @SuppressWarnings("unchecked")
        Map<String, Object> flow = mapper.readValue(json, Map.class);

        Map<String, Object> validation = flowEngine.validateFlow(flow);
        assertEquals(true, validation.get("valid"), String.valueOf(validation.get("errors")));

        Campaign flowCampaign = campaignService.create(new CampaignRequest(
                "Altitude Higher Level E2E", "altitude_welcome_promo", "en", "WELCOME20"));
        flowEngine.saveFlow(flowCampaign.getId(), flow);
        flowEngine.publish(flowCampaign.getId());

        Map<String, Object> start = flowEngine.start(
                flowCampaign.getId(), List.of(c1.getId(), c2.getId(), c3.getId()),
                "e2e-altitude-hl-1", true);
        flowEngine.processQueuedFlowStates(50);
        assertEquals(3, start.get("started"));

        flowEngine.simulateReply(flowCampaign.getId(), c1.getId(), "Strength");
        Map<String, Object> ra = flowEngine.simulateReply(flowCampaign.getId(), c1.getId(), "Discover Forge");
        assertEquals("COMPLETED", ra.get("state"));
        assertEquals("STRENGTH", ra.get("interest"));
        assertEquals("MOUNTAIN_FORGE", ra.get("productInterest"));

        flowEngine.simulateReply(flowCampaign.getId(), c2.getId(), "Energy");
        Map<String, Object> rb = flowEngine.simulateReply(flowCampaign.getId(), c2.getId(), "Discover Blood");
        assertEquals("COMPLETED", rb.get("state"));
        assertEquals("ENERGY", rb.get("interest"));
        assertEquals("MOUNTAIN_BLOOD", rb.get("productInterest"));

        flowEngine.simulateReply(flowCampaign.getId(), c3.getId(), "Focus");
        flowEngine.simulateReply(flowCampaign.getId(), c3.getId(), "Coffee");
        Map<String, Object> rc = flowEngine.simulateReply(flowCampaign.getId(), c3.getId(), "Choose Coffee");
        assertEquals("COMPLETED", rc.get("state"));
        assertEquals("FOCUS", rc.get("interest"));
        assertEquals("BOARDROOM_BLACK", rc.get("productInterest"));

        Map<String, Object> analytics = flowEngine.flowAnalytics(flowCampaign.getId());
        assertEquals(3L, ((Number) analytics.get("completed")).longValue());
        assertEquals(1L, ((Number) analytics.get("strength")).longValue());
        assertEquals(1L, ((Number) analytics.get("energy")).longValue());
        assertEquals(1L, ((Number) analytics.get("focus")).longValue());

        List<CampaignState> all = states.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, flowCampaign.getId());
        assertEquals(3, all.size());
        assertFalse(events.findByTenantIdAndCampaignIdAndDeletedFalseOrderByEventTimeDesc(tenantId, flowCampaign.getId()).isEmpty());
        assertFalse(messages.findAll().isEmpty());
    }
}
