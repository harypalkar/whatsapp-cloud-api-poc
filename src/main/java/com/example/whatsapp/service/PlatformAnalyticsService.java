package com.example.whatsapp.service;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.repository.CampaignRepository;
import com.example.whatsapp.repository.CustomerRepository;
import com.example.whatsapp.repository.MessageEventRepository;
import com.example.whatsapp.tenant.Tenants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PlatformAnalyticsService {

    private final CustomerRepository customerRepository;
    private final CampaignRepository campaignRepository;
    private final MessageEventRepository messageEventRepository;

    public Map<String, Object> dashboard() {
        Long companyId = Tenants.currentCompanyId();
        long total = customerRepository.countByCompanyId(companyId);
        long optedIn = customerRepository.countByCompanyIdAndMarketingOptInTrue(companyId);
        long eligible = customerRepository.countByCompanyIdAndMarketingEligibility(companyId, MarketingEligibility.ELIGIBLE);
        long blocked = customerRepository.countByCompanyIdAndMarketingEligibility(companyId, MarketingEligibility.TEMPORARILY_BLOCKED);
        long optedOut = customerRepository.countByCompanyIdAndMarketingEligibility(companyId, MarketingEligibility.OPTED_OUT);
        long sent = messageEventRepository.countByCompanyIdAndStatus(companyId, "SENT");
        long delivered = messageEventRepository.countByCompanyIdAndStatus(companyId, "DELIVERED");
        long read = messageEventRepository.countByCompanyIdAndStatus(companyId, "READ");
        long replied = messageEventRepository.countByCompanyIdAndStatus(companyId, "REPLIED");
        long failed = messageEventRepository.countByCompanyIdAndStatus(companyId, "FAILED");
        long code131049 = messageEventRepository.countByCompanyIdAndErrorCode(companyId, "131049");
        long denom = Math.max(sent, 1);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalCustomers", total);
        out.put("optedInCustomers", optedIn);
        out.put("marketingEligible", eligible);
        out.put("temporarilyBlocked", blocked);
        out.put("optedOut", optedOut);
        out.put("campaigns", campaignRepository.countByCompanyId(companyId));
        out.put("sent", sent);
        out.put("delivered", delivered);
        out.put("read", read);
        out.put("replied", replied);
        out.put("failed", failed);
        out.put("code131049", code131049);
        out.put("deliveryRate", rate(delivered, denom));
        out.put("readRate", rate(read, denom));
        out.put("replyRate", rate(replied, denom));
        out.put("failureRate", rate(failed, denom));
        out.put("code131049Rate", rate(code131049, denom));
        return out;
    }

    public Map<String, Object> campaign(Long campaignId) {
        long sent = messageEventRepository.countByCampaignIdAndStatus(campaignId, "SENT");
        long delivered = messageEventRepository.countByCampaignIdAndStatus(campaignId, "DELIVERED");
        long read = messageEventRepository.countByCampaignIdAndStatus(campaignId, "READ");
        long replied = messageEventRepository.countByCampaignIdAndStatus(campaignId, "REPLIED");
        long failed = messageEventRepository.countByCampaignIdAndStatus(campaignId, "FAILED");
        long code131049 = messageEventRepository.countByCampaignIdAndErrorCode(campaignId, "131049");
        long denom = Math.max(sent, 1);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sent", sent);
        out.put("delivered", delivered);
        out.put("read", read);
        out.put("replied", replied);
        out.put("failed", failed);
        out.put("code131049", code131049);
        out.put("deliveryRate", rate(delivered, denom));
        out.put("readRate", rate(read, denom));
        out.put("replyRate", rate(replied, denom));
        out.put("failureRate", rate(failed, denom));
        out.put("code131049Rate", rate(code131049, denom));
        return out;
    }

    private static double rate(long num, long denom) {
        return Math.round((num * 10000.0) / denom) / 100.0;
    }
}
