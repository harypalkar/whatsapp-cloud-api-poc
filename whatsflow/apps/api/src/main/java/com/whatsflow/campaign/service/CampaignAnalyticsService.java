package com.whatsflow.campaign.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignRecipient;
import com.whatsflow.campaign.dto.CampaignAnalyticsDto;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.crm.domain.Conversion;
import com.whatsflow.crm.domain.Lead;
import com.whatsflow.crm.repository.ConversionRepository;
import com.whatsflow.crm.repository.LeadRepository;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CampaignAnalyticsService {
    private final CampaignRepository campaigns;
    private final CampaignRecipientRepository recipients;
    private final LeadRepository leads;
    private final ConversionRepository conversions;

    public CampaignAnalyticsService(CampaignRepository campaigns, CampaignRecipientRepository recipients,
                                    LeadRepository leads, ConversionRepository conversions) {
        this.campaigns = campaigns;
        this.recipients = recipients;
        this.leads = leads;
        this.conversions = conversions;
    }

    @Transactional(readOnly = true)
    public CampaignAnalyticsDto analytics(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign c = campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
        List<CampaignRecipient> list = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        int queued = (int) list.stream().filter(r -> "QUEUED".equals(r.getStatus()) || "PROCESSING".equals(r.getStatus())).count();
        int sent = (int) list.stream().filter(r -> List.of("SENT", "DELIVERED", "READ", "CONVERTED").contains(r.getStatus())).count();
        int delivered = (int) list.stream().filter(r -> List.of("DELIVERED", "READ", "CONVERTED").contains(r.getStatus())).count();
        int read = (int) list.stream().filter(r -> List.of("READ", "CONVERTED").contains(r.getStatus())).count();
        int failed = (int) list.stream().filter(r -> "FAILED".equals(r.getStatus())).count();
        int replies = (int) list.stream().filter(CampaignRecipient::isReplyReceived).count();
        int interested = (int) list.stream().filter(r -> "YES".equalsIgnoreCase(r.getIntent())
                || "INTERESTED".equalsIgnoreCase(r.getIntent())
                || "PROMO_INTERESTED".equalsIgnoreCase(r.getIntent())).count();

        List<Lead> campaignLeads = leads.findAll().stream()
                .filter(l -> tenantId.equals(l.getTenantId()) && !l.isDeleted())
                .filter(l -> campaignId.equals(l.getCampaignId())
                        || list.stream().anyMatch(r -> r.getCustomerId().equals(l.getCustomerId())))
                .toList();
        int leadCount = campaignLeads.size();
        int qualified = (int) campaignLeads.stream()
                .filter(l -> List.of("QUALIFIED", "PROPOSAL", "WON", "CONVERTED").contains(l.getStatus()))
                .count();

        List<Conversion> convs = conversions.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        BigDecimal revenue = convs.stream().map(Conversion::getAmount).filter(a -> a != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cost = c.getCost() == null ? BigDecimal.ZERO : c.getCost();

        return new CampaignAnalyticsDto(
                campaignId,
                c.getTotalAudience() > 0 ? c.getTotalAudience() : list.size(),
                c.getEligibleCount() > 0 ? c.getEligibleCount() : list.size(),
                queued, sent, delivered, read, failed, replies, interested,
                leadCount, qualified, convs.size(), revenue, cost,
                rate(delivered, sent), rate(read, delivered > 0 ? delivered : sent),
                rate(replies, delivered > 0 ? delivered : sent),
                rate(leadCount, sent), rate(convs.size(), leadCount > 0 ? leadCount : sent),
                roi(revenue, cost)
        );
    }

    @Transactional
    public CampaignAnalyticsDto recomputeAndPersist(UUID campaignId) {
        CampaignAnalyticsDto dto = analytics(campaignId);
        UUID tenantId = TenantContext.requireTenantId();
        campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId).ifPresent(c -> {
            c.setSentCount(dto.sent());
            c.setDeliveredCount(dto.delivered());
            c.setReadCount(dto.read());
            c.setFailedCount(dto.failed());
            c.setReplyCount(dto.replies());
            c.setLeadCount(dto.leads());
            c.setConversionCount(dto.conversions());
            c.setRevenue(dto.revenue());
            campaigns.save(c);
        });
        return dto;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        UUID tenantId = TenantContext.requireTenantId();
        List<Campaign> all = campaigns.findByTenantIdAndDeletedFalse(tenantId,
                org.springframework.data.domain.Pageable.unpaged()).getContent();
        Map<String, Object> m = new HashMap<>();
        m.put("totalCampaigns", all.size());
        m.put("running", all.stream().filter(c -> "RUNNING".equals(c.getStatus())).count());
        m.put("scheduled", all.stream().filter(c -> "SCHEDULED".equals(c.getStatus())).count());
        m.put("completed", all.stream().filter(c -> "COMPLETED".equals(c.getStatus())).count());
        m.put("messagesSent", all.stream().mapToInt(Campaign::getSentCount).sum());
        m.put("delivered", all.stream().mapToInt(Campaign::getDeliveredCount).sum());
        m.put("read", all.stream().mapToInt(Campaign::getReadCount).sum());
        m.put("replies", all.stream().mapToInt(Campaign::getReplyCount).sum());
        m.put("leads", all.stream().mapToInt(Campaign::getLeadCount).sum());
        m.put("conversions", all.stream().mapToInt(Campaign::getConversionCount).sum());
        m.put("revenue", all.stream().map(c -> c.getRevenue() == null ? BigDecimal.ZERO : c.getRevenue())
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        return m;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> funnel(UUID campaignId) {
        CampaignAnalyticsDto a = analytics(campaignId);
        return Map.of(
                "audience", a.totalAudience(),
                "eligible", a.eligible(),
                "sent", a.sent(),
                "delivered", a.delivered(),
                "read", a.read(),
                "replies", a.replies(),
                "leads", a.leads(),
                "conversions", a.conversions(),
                "revenue", a.revenue()
        );
    }

    private double rate(int num, int den) {
        if (den <= 0) return 0;
        return BigDecimal.valueOf(num * 100.0 / den).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private double roi(BigDecimal revenue, BigDecimal cost) {
        if (cost == null || cost.compareTo(BigDecimal.ZERO) <= 0) {
            return revenue == null || revenue.compareTo(BigDecimal.ZERO) == 0 ? 0 : 100;
        }
        return revenue.subtract(cost).multiply(BigDecimal.valueOf(100))
                .divide(cost, 2, RoundingMode.HALF_UP).doubleValue();
    }
}
