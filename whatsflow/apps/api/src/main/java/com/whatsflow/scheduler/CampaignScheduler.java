package com.whatsflow.scheduler;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignFollowUpConfig;
import com.whatsflow.campaign.domain.CampaignRecipient;
import com.whatsflow.campaign.repository.CampaignFollowUpConfigRepository;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.campaign.service.CampaignEventService;
import com.whatsflow.campaign.service.CampaignExecutionService;
import com.whatsflow.campaign.service.CampaignFlowEngine;
import com.whatsflow.config.CampaignWorkerProperties;
import com.whatsflow.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class CampaignScheduler {
    private static final Logger log = LoggerFactory.getLogger(CampaignScheduler.class);

    private final CampaignRepository campaigns;
    private final CampaignExecutionService execution;
    private final CampaignFlowEngine flowEngine;
    private final CampaignRecipientRepository recipients;
    private final CampaignFollowUpConfigRepository followUps;
    private final CampaignEventService events;
    private final CampaignWorkerProperties workerProps;

    public CampaignScheduler(CampaignRepository campaigns, CampaignExecutionService execution,
                             CampaignFlowEngine flowEngine,
                             CampaignRecipientRepository recipients, CampaignFollowUpConfigRepository followUps,
                             CampaignEventService events, CampaignWorkerProperties workerProps) {
        this.campaigns = campaigns;
        this.execution = execution;
        this.flowEngine = flowEngine;
        this.recipients = recipients;
        this.followUps = followUps;
        this.events = events;
        this.workerProps = workerProps;
    }

    @Scheduled(fixedDelayString = "${whatsflow.campaign.schedule-delay-ms:60000}")
    @Transactional
    public void promoteDueCampaigns() {
        List<Campaign> due = campaigns.findByStatusAndDeletedFalse("SCHEDULED");
        Instant now = Instant.now();
        for (Campaign c : due) {
            if (c.getScheduledAt() != null && !c.getScheduledAt().isAfter(now)) {
                try {
                    TenantContext.setTenantId(c.getTenantId());
                    c.setStatus("RUNNING");
                    campaigns.save(c);
                    List<CampaignRecipient> existing = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(
                            c.getTenantId(), c.getId());
                    if (existing.isEmpty()) {
                        // audience must already be prepared; mark event only
                        events.record(c.getTenantId(), c.getId(), null, "CAMPAIGN_STARTED", "{}");
                    }
                    log.info("Campaign {} moved to RUNNING", c.getId());
                } finally {
                    TenantContext.clear();
                }
            }
        }
    }

    @Scheduled(fixedDelayString = "${whatsflow.campaign.worker-delay-ms:10000}")
    public void processQueuedMessages() {
        if (!workerProps.isAutoSendEnabled()) {
            return;
        }
        execution.processAllQueued(25);
    }

    @Scheduled(fixedDelayString = "${whatsflow.campaign.flow-worker-delay-ms:5000}")
    public void processQueuedFlowCampaigns() {
        // Always drain QUEUED flow states so Start (processNow) leftovers still send
        // even when launch auto-send is off.
        flowEngine.processQueuedFlowStates(25);
    }

    @Scheduled(fixedDelayString = "${whatsflow.campaign.followup-delay-ms:60000}")
    @Transactional
    public void processNoReplyFollowUps() {
        List<CampaignFollowUpConfig> configs = followUps.findAll().stream()
                .filter(f -> !f.isDeleted() && f.isEnabled())
                .toList();
        Instant now = Instant.now();
        for (CampaignFollowUpConfig cfg : configs) {
            List<CampaignRecipient> list = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(
                    cfg.getTenantId(), cfg.getCampaignId());
            for (CampaignRecipient r : list) {
                if (r.isReplyReceived()) continue;
                if (r.getSentAt() == null) continue;
                if (!List.of("SENT", "DELIVERED", "READ").contains(r.getStatus())) continue;
                Instant due = r.getSentAt().plus(cfg.getWaitMinutes(), ChronoUnit.MINUTES);
                if (due.isAfter(now)) continue;
                events.record(cfg.getTenantId(), cfg.getCampaignId(), r.getId(),
                        "NO_REPLY_FOLLOW_UP", "{\"waitMinutes\":" + cfg.getWaitMinutes() + "}");
            }
        }
    }
}
