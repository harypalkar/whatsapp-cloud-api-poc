package com.whatsflow.customer;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.CampaignCamTestBase;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.service.CampaignFlowEngine;
import com.whatsflow.campaign.service.CampaignService;
import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.domain.CustomerMarketingEligibilityHistory;
import com.whatsflow.customer.domain.MarketingEligibility;
import com.whatsflow.customer.service.MarketingEligibilityService;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketingEligibilityServiceTest extends CampaignCamTestBase {

    @Autowired MarketingEligibilityService eligibility;
    @Autowired MessageRepository messages;
    @Autowired ConversationRepository conversations;
    @Autowired CampaignFlowEngine flowEngine;
    @Autowired CampaignService campaignService;

    @Test
    void eligibleCustomerCanSend() {
        c1.setMarketingEligibility(MarketingEligibility.ELIGIBLE);
        c1.setLastEngagementAt(Instant.now());
        customers.save(c1);
        Map<String, Object> d = eligibility.evaluate(c1);
        assertEquals(MarketingEligibility.ACTION_SEND, d.get("action"));
        assertEquals(MarketingEligibility.ELIGIBLE, d.get("status"));
    }

    @Test
    void waitingCustomerAttemptOnceAllowed() {
        c3.setMarketingEligibility(MarketingEligibility.WAITING_FOR_ENGAGEMENT);
        customers.save(c3);
        Map<String, Object> d = eligibility.evaluate(c3);
        assertEquals(MarketingEligibility.ACTION_SEND, d.get("action"));
        assertEquals(MarketingEligibility.WAITING_FOR_ENGAGEMENT, d.get("status"));
    }

    @Test
    void inboundReplyMakesEligibleAndWritesHistory() {
        c3.setMarketingEligibility(MarketingEligibility.WAITING_FOR_ENGAGEMENT);
        customers.save(c3);
        eligibility.onInboundReply(c3, campaign.getId(), UUID.randomUUID());
        Customer reloaded = customers.findById(c3.getId()).orElseThrow();
        assertEquals(MarketingEligibility.ELIGIBLE, reloaded.getMarketingEligibility());
        List<CustomerMarketingEligibilityHistory> hist = eligibility.history(c3.getId());
        assertTrue(hist.stream().anyMatch(h -> MarketingEligibility.ELIGIBLE.equals(h.getNewStatus())));
        Map<String, Object> snap = eligibility.snapshot(c3.getId());
        assertTrue(Boolean.TRUE.equals(snap.get("recentlyEngaged")) || snap.get("engagementNote") != null);
    }

    @Test
    void error131049BlocksAndDoesNotRetry() {
        eligibility.onMarketing131049(c3, campaign.getId(), UUID.randomUUID(), "[{\"code\":131049}]");
        Customer blocked = customers.findById(c3.getId()).orElseThrow();
        assertEquals(MarketingEligibility.TEMPORARILY_BLOCKED, blocked.getMarketingEligibility());
        assertEquals(1, blocked.getMarketing131049Count());
        assertEquals("131049", blocked.getLastRestrictedErrorCode());
        Map<String, Object> d = eligibility.evaluate(blocked);
        assertEquals(MarketingEligibility.ACTION_SKIP, d.get("action"));
        assertEquals("TEMPORARILY_BLOCKED", d.get("skipReason"));
        eligibility.onMarketing131049(blocked, campaign.getId(), UUID.randomUUID(), "[{\"code\":131049}]");
        Customer again = customers.findById(c3.getId()).orElseThrow();
        assertEquals(2, again.getMarketing131049Count());
        assertEquals(MarketingEligibility.ACTION_SKIP, eligibility.evaluate(again).get("action"));
    }

    @Test
    void blockedAndOptedOutAreSkippedOnCampaignStart() {
        Map<String, Object> flow = Map.of(
                "entryNode", "ENTRY_001",
                "nodes", List.of(
                        Map.of("id", "ENTRY_001", "type", "MESSAGE", "body", "Hi", "nextNode", "END"),
                        Map.of("id", "END", "type", "END", "body", "done")
                )
        );
        Campaign flowCampaign = campaignService.create(new CampaignRequest(
                "Eligibility skip", "altitude_welcome_promo", "en", "WELCOME20"));
        flowEngine.saveFlow(flowCampaign.getId(), flow);
        flowEngine.publish(flowCampaign.getId());
        eligibility.onMarketing131049(c3, flowCampaign.getId(), UUID.randomUUID(), "[{\"code\":131049}]");
        Map<String, Object> start = flowEngine.start(flowCampaign.getId(),
                List.of(c1.getId(), optedOut.getId(), c3.getId()), "elig-skip-1", true, true);
        assertEquals(2L, ((Number) start.get("skipped")).longValue());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) start.get("recipients");
        long skipped = rows.stream().filter(r -> "SKIPPED".equals(r.get("status"))).count();
        assertTrue(skipped >= 2);
        assertTrue(rows.stream().noneMatch(r ->
                "SKIPPED".equals(r.get("status")) && c1.getId().equals(r.get("customerId"))));
    }

    @Test
    void campaignSummaryCountsEligibility() {
        eligibility.onMarketing131049(c3, campaign.getId(), UUID.randomUUID(), "[{\"code\":131049}]");
        Map<String, Object> summary = eligibility.tenantSummary();
        assertTrue(((Number) summary.get("eligible")).longValue() >= 2);
        assertTrue(((Number) summary.get("temporarilyBlocked")).longValue() >= 1);
        assertTrue(((Number) summary.get("optedOut")).longValue() >= 1);
    }

    @Test
    void optedOutNeverSendable() {
        Map<String, Object> d = eligibility.evaluate(optedOut);
        assertEquals(MarketingEligibility.ACTION_SKIP, d.get("action"));
        assertEquals("OPTED_OUT", d.get("skipReason"));
    }

    @Test
    void bootstrapFromExisting131049() {
        Conversation conv = new Conversation();
        conv.setTenantId(tenantId);
        conv.setCustomerId(c3.getId());
        conv.setStatus("OPEN");
        conv = conversations.save(conv);
        Message failed = new Message();
        failed.setTenantId(tenantId);
        failed.setConversationId(conv.getId());
        failed.setCustomerId(c3.getId());
        failed.setCampaignId(campaign.getId());
        failed.setDirection("OUT");
        failed.setType("template");
        failed.setBody("promo");
        failed.setDeliveryStatus("FAILED");
        failed.setMetaErrorsJson("[{\"code\":131049,\"title\":\"Health\"}]");
        failed.setFailedAt(Instant.now());
        messages.save(failed);
        eligibility.bootstrapFromMessages(c3);
        Customer blocked = customers.findById(c3.getId()).orElseThrow();
        assertEquals(MarketingEligibility.TEMPORARILY_BLOCKED, blocked.getMarketingEligibility());
    }

    @Test
    void tenantIsolationOnSnapshot() {
        createOtherTenantCustomerConflictPhone();
        Customer foreign = customers.findByTenantIdAndMobileE164AndDeletedFalse(otherTenantId, "+917506426501")
                .orElseThrow();
        assertThrows(Exception.class, () -> eligibility.snapshot(foreign.getId()));
        Map<String, Object> mine = eligibility.snapshot(c1.getId());
        assertEquals(c1.getId(), mine.get("customerId"));
        assertNotEquals(foreign.getId(), mine.get("customerId"));
    }
}
