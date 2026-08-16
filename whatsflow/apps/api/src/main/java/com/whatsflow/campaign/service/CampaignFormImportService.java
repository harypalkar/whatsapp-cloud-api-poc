package com.whatsflow.campaign.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignAudience;
import com.whatsflow.campaign.dto.CampaignForm;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.repository.CampaignAudienceRepository;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.*;

@Service
public class CampaignFormImportService {

    private final CampaignService campaigns;
    private final CampaignOrchestrator orchestrator;
    private final CampaignExecutionService execution;
    private final CampaignAnalyticsService analytics;
    private final CampaignFlowEngine flowEngine;
    private final CampaignAudienceRepository audiences;
    private final CustomerRepository customers;
    private final ObjectMapper mapper;

    public CampaignFormImportService(CampaignService campaigns,
                                     CampaignOrchestrator orchestrator,
                                     CampaignExecutionService execution,
                                     CampaignAnalyticsService analytics,
                                     CampaignFlowEngine flowEngine,
                                     CampaignAudienceRepository audiences,
                                     CustomerRepository customers,
                                     ObjectMapper mapper) {
        this.campaigns = campaigns;
        this.orchestrator = orchestrator;
        this.execution = execution;
        this.analytics = analytics;
        this.flowEngine = flowEngine;
        this.audiences = audiences;
        this.customers = customers;
        this.mapper = mapper;
    }

    @Transactional
    public Map<String, Object> importForm(CampaignForm form, boolean runNow) {
        if (form == null || form.campaign() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "campaign block is required");
        }
        CampaignForm.CampaignSpec spec = form.campaign();
        boolean hasFlow = form.flow() != null && !form.flow().isEmpty();
        if (!StringUtils.hasText(spec.name())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "campaign.name is required");
        }
        if (!hasFlow && !StringUtils.hasText(spec.templateName())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "campaign.templateName is required (or provide flow)");
        }

        UUID tenantId = TenantContext.requireTenantId();
        List<Customer> audience = upsertRecipients(tenantId, form.recipients());

        String trackingJson;
        try {
            Map<String, Object> tracking = new LinkedHashMap<>();
            tracking.put("formVersion", form.formVersion() == null ? "1.0" : form.formVersion());
            tracking.put("templateBodyParameters", spec.templateBodyParameters() == null ? List.of() : spec.templateBodyParameters());
            tracking.put("tracking", spec.tracking() == null ? Map.of() : spec.tracking());
            tracking.put("recipientMobiles", audience.stream().map(Customer::getMobileE164).toList());
            if (hasFlow) tracking.put("flowMode", true);
            trackingJson = mapper.writeValueAsString(tracking);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to serialize campaign form");
        }

        CampaignRequest req = new CampaignRequest(
                spec.name(),
                spec.description(),
                spec.objective() == null ? "MARKETING" : spec.objective(),
                spec.channel() == null ? "WHATSAPP" : spec.channel(),
                null,
                null,
                StringUtils.hasText(spec.templateName()) ? spec.templateName() : "altitude_welcome_promo",
                spec.language() == null ? "en" : spec.language(),
                spec.promoCode(),
                spec.scheduleType() == null ? "IMMEDIATE" : spec.scheduleType(),
                null,
                "Asia/Kolkata",
                null,
                null,
                null,
                null,
                null,
                trackingJson,
                spec.approvalRequired() != null && spec.approvalRequired(),
                null,
                audience.stream().map(Customer::getId).toList(),
                null
        );

        Campaign campaign = campaigns.create(req);

        CampaignAudience snap = new CampaignAudience();
        snap.setTenantId(tenantId);
        snap.setCampaignId(campaign.getId());
        snap.setName(spec.name() + " audience");
        snap.setSourceType(hasFlow ? "JSON_FLOW" : "JSON_FORM");
        try {
            snap.setFilterJson(mapper.writeValueAsString(Map.of(
                    "formVersion", form.formVersion() == null ? "1.0" : form.formVersion(),
                    "source", hasFlow ? "JSON_FLOW" : "JSON_FORM",
                    "mobiles", audience.stream().map(Customer::getMobileE164).toList()
            )));
        } catch (Exception e) {
            snap.setFilterJson("{\"source\":\"JSON_FORM\"}");
        }
        snap.setTotalCount(audience.size());
        snap.setValidCount(audience.size());
        snap.setEligibleCount(audience.size());
        audiences.save(snap);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("campaignId", campaign.getId());
        out.put("campaignName", campaign.getName());
        out.put("status", campaign.getStatus());
        out.put("templateName", campaign.getTemplateName());
        out.put("promoCode", campaign.getPromoCode());
        out.put("audienceCount", audience.size());
        out.put("flowMode", hasFlow);
        out.put("recipients", audience.stream().map(c -> Map.of(
                "customerId", c.getId(),
                "name", Objects.toString(c.getName(), ""),
                "mobile", Objects.toString(c.getMobileE164(), "")
        )).toList());
        out.put("audienceId", snap.getId());

        if (hasFlow) {
            flowEngine.saveFlow(campaign.getId(), form.flow());
            out.put("next", Map.of(
                    "validate", "POST /api/v1/campaigns/" + campaign.getId() + "/flow/validate",
                    "publish", "POST /api/v1/campaigns/" + campaign.getId() + "/flow/publish",
                    "start", "POST /api/v1/campaigns/" + campaign.getId() + "/flow/start"
            ));
            boolean shouldRun = runNow || (form.launch() != null && form.launch().autoLaunchOrFalse());
            if (shouldRun) {
                flowEngine.publish(campaign.getId());
                CampaignForm.LaunchSpec launch = form.launch() != null ? form.launch()
                        : new CampaignForm.LaunchSpec(true, true, true, "flow-" + campaign.getId(), false, false);
                String idem = StringUtils.hasText(launch.idempotencyKey())
                        ? launch.idempotencyKey()
                        : ("flow-run-" + campaign.getId());
                Map<String, Object> startResult = flowEngine.start(
                        campaign.getId(),
                        audience.stream().map(Customer::getId).toList(),
                        idem,
                        launch.confirmRealOrFalse());
                flowEngine.processQueuedFlowStates(50);
                out.put("flowStart", startResult);
                out.put("status", "RUNNING");
            }
            return out;
        }

        out.put("next", Map.of(
                "validate", "POST /api/v1/campaigns/" + campaign.getId() + "/validate",
                "launch", "POST /api/v1/campaigns/" + campaign.getId() + "/launch",
                "launchBody", Map.of(
                        "customerIds", audience.stream().map(Customer::getId).toList(),
                        "idempotencyKey", form.launch() != null && StringUtils.hasText(form.launch().idempotencyKey())
                                ? form.launch().idempotencyKey()
                                : ("form-" + campaign.getId())
                )
        ));

        boolean shouldRun = runNow || (form.launch() != null && form.launch().autoLaunchOrFalse());
        if (shouldRun) {
            CampaignForm.LaunchSpec launch = form.launch() != null ? form.launch()
                    : new CampaignForm.LaunchSpec(true, true, true, "form-" + campaign.getId(), false);
            String idem = StringUtils.hasText(launch.idempotencyKey())
                    ? launch.idempotencyKey()
                    : ("form-run-" + campaign.getId());
            Map<String, Object> launchResult;
            if (launch.syncOrFalse()) {
                launchResult = orchestrator.launchImmediate(campaign.getId(), audience, idem, false);
            } else {
                launchResult = execution.launch(campaign.getId(), audience, idem, false);
                if (launchResult.get("executionId") instanceof UUID execId) {
                    execution.processQueuedBatch(tenantId, execId, Math.max(50, audience.size()));
                    analytics.recomputeAndPersist(campaign.getId());
                }
            }
            out.put("launch", launchResult);
            out.put("status", "RUNNING");
        }
        return out;
    }

    private List<Customer> upsertRecipients(UUID tenantId, List<CampaignForm.RecipientSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "recipients[] is required (at least one mobile)");
        }
        List<Customer> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (CampaignForm.RecipientSpec r : specs) {
            if (r == null || !StringUtils.hasText(r.mobile())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Each recipient needs mobile");
            }
            String digits = r.mobile().replaceAll("[^0-9]", "");
            if (digits.length() < 10) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid mobile: " + r.mobile());
            }
            if (!seen.add(digits)) {
                throw new BusinessException(ErrorCode.CONFLICT, "Duplicate mobile in form: " + digits);
            }
            String e164 = digits.startsWith("91") && digits.length() >= 12 ? "+" + digits : "+91" + digits.substring(Math.max(0, digits.length() - 10));
            // Prefer exact +E164, then digits-only variants
            Customer customer = customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, e164)
                    .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, digits))
                    .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, "+" + digits))
                    .orElseGet(() -> {
                        Customer c = new Customer();
                        c.setTenantId(tenantId);
                        c.setMobileE164(e164);
                        c.setName(StringUtils.hasText(r.name()) ? r.name() : ("Customer " + digits.substring(digits.length() - 4)));
                        c.setEmail(r.email());
                        c.setOptedIn(true);
                        c.setBlacklisted(false);
                        if (r.attributes() != null && !r.attributes().isEmpty()) {
                            try {
                                c.setAttributesJson(mapper.writeValueAsString(r.attributes()));
                            } catch (Exception ignored) {
                                c.setAttributesJson("{}");
                            }
                        } else {
                            c.setAttributesJson("{\"source\":\"campaign-form\"}");
                        }
                        return customers.save(c);
                    });
            if (StringUtils.hasText(r.name()) && !StringUtils.hasText(customer.getName())) {
                customer.setName(r.name());
                customers.save(customer);
            }
            if (!customer.isOptedIn()) {
                customer.setOptedIn(true);
                customers.save(customer);
            }
            list.add(customer);
        }
        return list;
    }
}
