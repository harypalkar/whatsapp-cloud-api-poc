package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignApproval;
import com.whatsflow.campaign.domain.CampaignApprovalHistory;
import com.whatsflow.campaign.repository.CampaignApprovalHistoryRepository;
import com.whatsflow.campaign.repository.CampaignApprovalRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class CampaignApprovalService {
    private final CampaignRepository campaigns;
    private final CampaignApprovalRepository approvals;
    private final CampaignApprovalHistoryRepository history;
    private final CampaignEventService events;

    public CampaignApprovalService(CampaignRepository campaigns, CampaignApprovalRepository approvals,
                                   CampaignApprovalHistoryRepository history, CampaignEventService events) {
        this.campaigns = campaigns;
        this.approvals = approvals;
        this.history = history;
        this.events = events;
    }

    @Transactional
    public Campaign submit(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign c = require(campaignId);
        if (!ListOf.draftLike(c.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Only DRAFT/rejected campaigns can be submitted");
        }
        c.setStatus("PENDING_APPROVAL");
        c.setApprovalRequired(true);
        c.setRejectionReason(null);
        campaigns.save(c);

        CampaignApproval a = new CampaignApproval();
        a.setTenantId(tenantId);
        a.setCampaignId(campaignId);
        a.setStatus("PENDING");
        a.setSubmittedBy(TenantContext.getUserId().orElse(null));
        a.setSubmittedAt(Instant.now());
        approvals.save(a);
        hist(tenantId, campaignId, a.getId(), "SUBMITTED", null);
        events.record(tenantId, campaignId, null, "CAMPAIGN_SUBMITTED", "{}");
        return c;
    }

    @Transactional
    public Campaign approve(UUID campaignId, String comments) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign c = require(campaignId);
        if (!"PENDING_APPROVAL".equals(c.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Campaign is not pending approval");
        }
        c.setStatus("APPROVED");
        campaigns.save(c);
        CampaignApproval a = latest(tenantId, campaignId);
        a.setStatus("APPROVED");
        a.setReviewedBy(TenantContext.getUserId().orElse(null));
        a.setReviewedAt(Instant.now());
        a.setComments(comments);
        approvals.save(a);
        hist(tenantId, campaignId, a.getId(), "APPROVED", comments);
        events.record(tenantId, campaignId, null, "CAMPAIGN_APPROVED", "{}");
        return c;
    }

    @Transactional
    public Campaign reject(UUID campaignId, String reason) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign c = require(campaignId);
        if (!"PENDING_APPROVAL".equals(c.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Campaign is not pending approval");
        }
        c.setStatus("DRAFT");
        c.setRejectionReason(reason);
        campaigns.save(c);
        CampaignApproval a = latest(tenantId, campaignId);
        a.setStatus("REJECTED");
        a.setReviewedBy(TenantContext.getUserId().orElse(null));
        a.setReviewedAt(Instant.now());
        a.setComments(reason);
        approvals.save(a);
        hist(tenantId, campaignId, a.getId(), "REJECTED", reason);
        events.record(tenantId, campaignId, null, "CAMPAIGN_REJECTED",
                "{\"reason\":\"" + (reason == null ? "" : reason.replace("\"", "'")) + "\"}");
        return c;
    }

    private CampaignApproval latest(UUID tenantId, UUID campaignId) {
        return approvals.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId).stream()
                .reduce((first, second) -> second)
                .orElseThrow(() -> new NotFoundException("Approval record not found"));
    }

    private void hist(UUID tenantId, UUID campaignId, UUID approvalId, String action, String reason) {
        CampaignApprovalHistory h = new CampaignApprovalHistory();
        h.setTenantId(tenantId);
        h.setCampaignId(campaignId);
        h.setApprovalId(approvalId);
        h.setAction(action);
        h.setActorUserId(TenantContext.getUserId().orElse(null));
        h.setReason(reason);
        history.save(h);
    }

    private Campaign require(UUID id) {
        return campaigns.findByIdAndTenantIdAndDeletedFalse(id, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
    }

    private static final class ListOf {
        static boolean draftLike(String s) {
            return "DRAFT".equals(s) || s == null;
        }
    }
}
