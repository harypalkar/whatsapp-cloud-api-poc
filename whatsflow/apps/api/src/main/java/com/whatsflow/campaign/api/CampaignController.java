package com.whatsflow.campaign.api;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignError;
import com.whatsflow.campaign.domain.CampaignEvent;
import com.whatsflow.campaign.domain.CampaignRecipient;
import com.whatsflow.campaign.domain.CampaignState;
import com.whatsflow.campaign.domain.CampaignVersion;
import com.whatsflow.campaign.dto.CampaignAnalyticsDto;
import com.whatsflow.campaign.dto.CampaignForm;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.dto.CampaignValidationResult;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.service.*;
import com.whatsflow.common.api.ApiResponse;
import com.whatsflow.config.CampaignWorkerProperties;
import com.whatsflow.crm.domain.Conversion;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.tenant.TenantContext;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/v1/campaigns")
@Tag(name = "Campaigns")
public class CampaignController {
    private final CampaignService service;
    private final CampaignOrchestrator orchestrator;
    private final CampaignValidationService validation;
    private final CampaignExecutionService execution;
    private final CampaignApprovalService approval;
    private final CampaignAnalyticsService analytics;
    private final CampaignConversionService conversion;
    private final CampaignEventService events;
    private final CampaignFormImportService formImport;
    private final CampaignFlowEngine flowEngine;
    private final CampaignRecipientRepository recipients;
    private final MessageRepository messages;
    private final CampaignWorkerProperties workerProps;

    public CampaignController(CampaignService service, CampaignOrchestrator orchestrator,
                              CampaignValidationService validation, CampaignExecutionService execution,
                              CampaignApprovalService approval, CampaignAnalyticsService analytics,
                              CampaignConversionService conversion, CampaignEventService events,
                              CampaignFormImportService formImport, CampaignFlowEngine flowEngine,
                              CampaignRecipientRepository recipients, MessageRepository messages,
                              CampaignWorkerProperties workerProps) {
        this.service = service;
        this.orchestrator = orchestrator;
        this.validation = validation;
        this.execution = execution;
        this.approval = approval;
        this.analytics = analytics;
        this.conversion = conversion;
        this.events = events;
        this.formImport = formImport;
        this.flowEngine = flowEngine;
        this.recipients = recipients;
        this.messages = messages;
        this.workerProps = workerProps;
    }

    @GetMapping
    public ApiResponse<Page<Campaign>> list(Pageable pageable) {
        return ApiResponse.ok(service.list(pageable));
    }

    @PostMapping
    public ApiResponse<Campaign> create(@Valid @RequestBody CampaignRequest req) {
        return ApiResponse.ok(service.create(req), "Campaign created successfully");
    }

    @PostMapping("/from-form")
    public ApiResponse<Map<String, Object>> fromForm(@RequestBody CampaignForm form) {
        return ApiResponse.ok(formImport.importForm(form, false), "Campaign form saved to database");
    }

    @PostMapping("/from-form/run")
    public ApiResponse<Map<String, Object>> fromFormRun(@RequestBody CampaignForm form) {
        return ApiResponse.ok(formImport.importForm(form, true), "Campaign form saved and launch started");
    }

    @PostMapping("/{id}/flow")
    public ApiResponse<CampaignVersion> saveFlow(@PathVariable UUID id, @RequestBody Map<String, Object> flow) {
        return ApiResponse.ok(flowEngine.saveFlow(id, flow), "Flow saved as new draft version");
    }

    @GetMapping("/{id}/flow")
    public ApiResponse<Map<String, Object>> getFlow(@PathVariable UUID id) {
        UUID tenantId = TenantContext.requireTenantId();
        return ApiResponse.ok(flowEngine.getLatestFlow(tenantId, id));
    }

    @PostMapping("/{id}/flow/validate")
    public ApiResponse<Map<String, Object>> validateFlow(@PathVariable UUID id, @RequestBody(required = false) Map<String, Object> flow) {
        if (flow == null || flow.isEmpty()) {
            UUID tenantId = TenantContext.requireTenantId();
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = (Map<String, Object>) flowEngine.getPublishedFlow(tenantId, id).get("flow");
            return ApiResponse.ok(flowEngine.validateFlow(parsed));
        }
        return ApiResponse.ok(flowEngine.validateFlow(flow));
    }

    @PostMapping("/{id}/flow/publish")
    public ApiResponse<CampaignVersion> publishFlow(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.publish(id), "Flow published");
    }

    @PostMapping("/{id}/flow/start")
    public ApiResponse<Map<String, Object>> startFlow(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        List<String> ids = body.get("customerIds") instanceof List<?> list
                ? list.stream().map(Object::toString).toList()
                : List.of();
        List<UUID> customerIds = ids.stream().map(UUID::fromString).toList();
        String idem = body.get("idempotencyKey") == null ? null : body.get("idempotencyKey").toString();
        boolean confirmReal = Boolean.TRUE.equals(body.get("confirmReal"));
        boolean processNow = Boolean.TRUE.equals(body.get("processNow")) || workerProps.isAutoSendEnabled();
        Map<String, Object> result = flowEngine.start(id, customerIds, idem, confirmReal, processNow);
        result.put("autoSendEnabled", workerProps.isAutoSendEnabled());
        return ApiResponse.ok(result, processNow
                ? "Flow campaign started — messages sending now"
                : "Flow queued — pass processNow=true to send immediately");
    }

    @PostMapping("/{id}/recipients")
    public ApiResponse<Map<String, Object>> addRecipient(@PathVariable UUID id, @RequestBody Map<String, String> body) {
        return ApiResponse.ok(flowEngine.addRecipient(id, body.get("name"), body.get("mobile")), "Recipient added");
    }

    @DeleteMapping("/{id}/recipients")
    public ApiResponse<Map<String, Object>> removeRecipient(@PathVariable UUID id, @RequestParam String mobile) {
        return ApiResponse.ok(flowEngine.removeRecipient(id, mobile), "Recipient removed");
    }

    @GetMapping("/{id}/flow/errors")
    public ApiResponse<List<CampaignError>> flowErrors(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.listFlowErrors(id));
    }

    @GetMapping("/{id}/flow/states")
    public ApiResponse<List<CampaignState>> flowStates(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.listStates(TenantContext.requireTenantId(), id));
    }

    @GetMapping("/{id}/flow/analytics")
    public ApiResponse<Map<String, Object>> flowAnalytics(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.flowAnalytics(id));
    }

    @GetMapping("/{id}/eligibility")
    public ApiResponse<Map<String, Object>> campaignEligibility(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.campaignEligibility(id));
    }

    @PostMapping("/{id}/eligibility/check")
    public ApiResponse<Map<String, Object>> checkCampaignEligibility(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.checkCampaignEligibility(id));
    }

    @GetMapping("/{id}/restricted-recipients")
    public ApiResponse<List<Map<String, Object>>> restrictedRecipients(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.restrictedRecipients(id));
    }

    @GetMapping("/{id}/export")
    public ApiResponse<List<Map<String, Object>>> exportRecipients(@PathVariable UUID id) {
        return ApiResponse.ok(flowEngine.exportRecipients(id));
    }

    @PostMapping("/{id}/flow/simulate-reply")
    public ApiResponse<Map<String, Object>> simulateFlowReply(@PathVariable UUID id, @RequestBody Map<String, String> body) {
        return ApiResponse.ok(flowEngine.simulateReply(id, UUID.fromString(body.get("customerId")), body.get("text")));
    }

    @GetMapping("/{id}")
    public ApiResponse<Campaign> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @PutMapping("/{id}")
    public ApiResponse<Campaign> update(@PathVariable UUID id, @Valid @RequestBody CampaignRequest req) {
        return ApiResponse.ok(service.update(id, req), "Campaign updated successfully");
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.softDelete(id);
        return ApiResponse.ok(null, "Campaign deleted");
    }

    @PostMapping("/{id}/validate")
    public ApiResponse<CampaignValidationResult> validate(@PathVariable UUID id,
                                                          @RequestParam(defaultValue = "true") boolean excludeOptOut,
                                                          @RequestParam(defaultValue = "true") boolean excludeBlacklist,
                                                          @RequestParam(required = false) String segment) {
        List<Customer> audience = orchestrator.selectAudience(id, excludeOptOut, excludeBlacklist, segment);
        return ApiResponse.ok(validation.validate(id, audience));
    }

    @PostMapping("/{id}/submit")
    public ApiResponse<Campaign> submit(@PathVariable UUID id) {
        return ApiResponse.ok(approval.submit(id));
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<Campaign> approve(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body) {
        return ApiResponse.ok(approval.approve(id, body == null ? null : body.get("comments")));
    }

    @PostMapping("/{id}/reject")
    public ApiResponse<Campaign> reject(@PathVariable UUID id, @RequestBody(required = false) Map<String, String> body) {
        return ApiResponse.ok(approval.reject(id, body == null ? null : body.get("reason")));
    }

    @GetMapping("/{id}/audience")
    public ApiResponse<List<Customer>> audience(@PathVariable UUID id,
                                                @RequestParam(defaultValue = "true") boolean excludeOptOut,
                                                @RequestParam(defaultValue = "true") boolean excludeBlacklist,
                                                @RequestParam(required = false) String segment) {
        return ApiResponse.ok(orchestrator.selectAudience(id, excludeOptOut, excludeBlacklist, segment));
    }

    @PostMapping("/{id}/preview")
    public ApiResponse<Map<String, Object>> preview(@PathVariable UUID id,
                                                    @RequestParam(defaultValue = "true") boolean excludeOptOut,
                                                    @RequestParam(defaultValue = "true") boolean excludeBlacklist,
                                                    @RequestParam(required = false) String segment) {
        List<Customer> audience = orchestrator.selectAudience(id, excludeOptOut, excludeBlacklist, segment);
        return ApiResponse.ok(orchestrator.preview(id, audience));
    }

    @PostMapping("/{id}/launch")
    public ApiResponse<Map<String, Object>> launch(@PathVariable UUID id, @RequestBody(required = false) Map<String, Object> body) {
        boolean excludeOptOut = body == null || !Boolean.FALSE.equals(body.get("excludeOptOut"));
        boolean excludeBlacklist = body == null || !Boolean.FALSE.equals(body.get("excludeBlacklist"));
        String segment = body != null && body.get("segment") != null ? body.get("segment").toString() : null;
        String idem = body != null && body.get("idempotencyKey") != null ? body.get("idempotencyKey").toString() : null;
        boolean ab = body != null && Boolean.TRUE.equals(body.get("abTest"));
        boolean sync = body != null && Boolean.TRUE.equals(body.get("sync"));
        boolean processNow = body != null && Boolean.TRUE.equals(body.get("processNow"));
        List<Customer> audience = resolveAudience(id, body, excludeOptOut, excludeBlacklist, segment);
        orchestrator.assertNoDuplicateAudience(id, audience);
        if (sync) {
            // Legacy/test path: immediate mock send
            return ApiResponse.ok(orchestrator.launchImmediate(id, audience, idem, ab));
        }
        Map<String, Object> result = execution.launch(id, audience, idem, ab);
        if (processNow || workerProps.isAutoSendEnabled()) {
            if (result.get("executionId") instanceof UUID execId) {
                execution.processQueuedBatch(TenantContext.requireTenantId(), execId, 50);
                analytics.recomputeAndPersist(id);
            }
        } else {
            result.put("hint", "Launch queued — pass processNow=true or enable whatsflow.campaign.auto-send-enabled to deliver");
        }
        return ApiResponse.ok(result, "Campaign launch queued");
    }

    @PostMapping("/{id}/schedule")
    public ApiResponse<Campaign> schedule(@PathVariable UUID id, @RequestBody Map<String, String> body) {
        if (body.containsKey("cron") || body.containsKey("recurrenceType")) {
            return ApiResponse.ok(orchestrator.scheduleRecurring(id,
                    body.getOrDefault("cron", body.get("recurrenceType"))));
        }
        return ApiResponse.ok(service.schedule(id, Instant.parse(body.get("scheduledAt"))));
    }

    @PostMapping("/{id}/pause")
    public ApiResponse<Campaign> pause(@PathVariable UUID id) {
        return ApiResponse.ok(service.transition(id, "PAUSED"));
    }

    @PostMapping("/{id}/resume")
    public ApiResponse<Campaign> resume(@PathVariable UUID id) {
        Campaign c = service.transition(id, "RUNNING");
        flowEngine.resumePausedStates(id);
        return ApiResponse.ok(c);
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Campaign> cancel(@PathVariable UUID id) {
        return ApiResponse.ok(service.transition(id, "CANCELLED"));
    }

    @PostMapping("/{id}/duplicate")
    public ApiResponse<Campaign> duplicate(@PathVariable UUID id) {
        return ApiResponse.ok(service.duplicate(id));
    }

    @GetMapping("/{id}/recipients")
    public ApiResponse<List<CampaignRecipient>> recipients(@PathVariable UUID id) {
        return ApiResponse.ok(recipients.findByTenantIdAndCampaignIdAndDeletedFalse(
                TenantContext.requireTenantId(), id));
    }

    @GetMapping("/{id}/customers")
    public ApiResponse<List<Map<String, Object>>> customers(@PathVariable UUID id) {
        UUID tenantId = TenantContext.requireTenantId();
        List<CampaignRecipient> list = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, id);
        List<Map<String, Object>> rows = list.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("customerId", r.getCustomerId());
            m.put("phone", r.getPhoneNumber());
            m.put("status", r.getStatus());
            m.put("sentAt", r.getSentAt());
            m.put("deliveredAt", r.getDeliveredAt());
            m.put("readAt", r.getReadAt());
            m.put("replyReceived", r.isReplyReceived());
            m.put("intent", r.getIntent());
            m.put("leadId", r.getLeadId());
            m.put("conversionId", r.getConversionId());
            return m;
        }).collect(Collectors.toList());
        return ApiResponse.ok(rows);
    }

    @GetMapping("/{id}/messages")
    public ApiResponse<List<Message>> campaignMessages(@PathVariable UUID id) {
        UUID tenantId = TenantContext.requireTenantId();
        return ApiResponse.ok(messages.findAll().stream()
                .filter(m -> tenantId.equals(m.getTenantId()) && id.equals(m.getCampaignId()) && !m.isDeleted())
                .toList());
    }

    @GetMapping("/{id}/events")
    public ApiResponse<List<CampaignEvent>> campaignEvents(@PathVariable UUID id) {
        return ApiResponse.ok(events.list(TenantContext.requireTenantId(), id));
    }

    @GetMapping("/{id}/timeline")
    public ApiResponse<List<CampaignEvent>> timeline(@PathVariable UUID id) {
        return ApiResponse.ok(events.list(TenantContext.requireTenantId(), id));
    }

    @GetMapping("/{id}/analytics")
    public ApiResponse<CampaignAnalyticsDto> campaignAnalytics(@PathVariable UUID id) {
        return ApiResponse.ok(analytics.recomputeAndPersist(id));
    }

    @GetMapping("/analytics/summary")
    public ApiResponse<Map<String, Object>> summary() {
        return ApiResponse.ok(analytics.summary());
    }

    @GetMapping("/{id}/analytics/funnel")
    public ApiResponse<Map<String, Object>> funnel(@PathVariable UUID id) {
        return ApiResponse.ok(analytics.funnel(id));
    }

    @GetMapping("/analytics/funnel")
    public ApiResponse<Map<String, Object>> funnelQuery(@RequestParam UUID campaignId) {
        return ApiResponse.ok(analytics.funnel(campaignId));
    }

    @GetMapping("/analytics/revenue")
    public ApiResponse<Map<String, Object>> revenue() {
        Map<String, Object> s = analytics.summary();
        return ApiResponse.ok(Map.of("revenue", s.get("revenue"), "conversions", s.get("conversions")));
    }

    @PostMapping("/{id}/follow-up")
    public ApiResponse<Map<String, Object>> followUp(@PathVariable UUID id) {
        events.record(TenantContext.requireTenantId(), id, null, "FOLLOW_UP_TRIGGERED", "{}");
        return ApiResponse.ok(Map.of("status", "QUEUED", "campaignId", id));
    }

    @PostMapping("/{id}/retry-failed")
    public ApiResponse<Map<String, Object>> retryFailed(@PathVariable UUID id) {
        UUID tenantId = TenantContext.requireTenantId();
        List<CampaignRecipient> failed = recipients.findByTenantIdAndCampaignIdAndStatusAndDeletedFalse(tenantId, id, "FAILED");
        int n = 0;
        for (CampaignRecipient r : failed) {
            if (r.getRetryCount() >= 3) continue;
            r.setStatus("QUEUED");
            r.setRetryCount(r.getRetryCount() + 1);
            r.setFailureReason(null);
            recipients.save(r);
            n++;
        }
        return ApiResponse.ok(Map.of("requeued", n));
    }

    @PostMapping("/{id}/ab-test")
    public ApiResponse<Map<String, Object>> abTest(@PathVariable UUID id, @RequestBody(required = false) Map<String, Object> body) {
        List<Customer> audience = orchestrator.selectAudience(id, true, true, null);
        String idem = body != null && body.get("idempotencyKey") != null ? body.get("idempotencyKey").toString() : null;
        return ApiResponse.ok(execution.launch(id, audience, idem, true));
    }

    @PostMapping("/leads/{leadId}/convert")
    public ApiResponse<Conversion> convertLead(@PathVariable UUID leadId, @RequestBody Map<String, Object> body) {
        BigDecimal amount = body.get("amount") == null ? BigDecimal.ZERO
                : new BigDecimal(body.get("amount").toString());
        return ApiResponse.ok(conversion.convert(leadId, amount));
    }

    @SuppressWarnings("unchecked")
    private List<Customer> resolveAudience(UUID id, Map<String, Object> body,
                                           boolean excludeOptOut, boolean excludeBlacklist, String segment) {
        UUID tenantId = TenantContext.requireTenantId();
        if (body != null && body.get("mobiles") instanceof List<?> mobiles && !mobiles.isEmpty()) {
            List<Customer> all = orchestrator.selectAudience(id, excludeOptOut, excludeBlacklist, segment);
            Set<String> want = mobiles.stream()
                    .map(o -> o.toString().replaceAll("[^0-9]", ""))
                    .collect(Collectors.toSet());
            return all.stream()
                    .filter(c -> {
                        String d = c.getMobileE164() == null ? "" : c.getMobileE164().replaceAll("[^0-9]", "");
                        return want.contains(d);
                    })
                    .toList();
        }
        if (body != null && body.get("customerIds") instanceof List<?> ids && !ids.isEmpty()) {
            Set<UUID> want = ids.stream().map(o -> UUID.fromString(o.toString())).collect(Collectors.toSet());
            return orchestrator.selectAudience(id, excludeOptOut, excludeBlacklist, segment).stream()
                    .filter(c -> want.contains(c.getId()) && tenantId.equals(c.getTenantId()))
                    .toList();
        }
        return orchestrator.selectAudience(id, excludeOptOut, excludeBlacklist, segment);
    }
}
