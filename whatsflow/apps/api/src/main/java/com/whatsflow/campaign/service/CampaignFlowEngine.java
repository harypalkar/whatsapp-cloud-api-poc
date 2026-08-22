package com.whatsflow.campaign.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.CampaignError;
import com.whatsflow.campaign.domain.CampaignEvent;
import com.whatsflow.campaign.repository.CampaignErrorRepository;
import com.whatsflow.campaign.domain.CampaignExecution;
import com.whatsflow.campaign.domain.CampaignRecipient;
import com.whatsflow.campaign.domain.CampaignState;
import com.whatsflow.campaign.domain.CampaignVersion;
import com.whatsflow.campaign.repository.CampaignEventRepository;
import com.whatsflow.campaign.repository.CampaignExecutionRepository;
import com.whatsflow.campaign.repository.CampaignRecipientRepository;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.campaign.repository.CampaignStateRepository;
import com.whatsflow.campaign.repository.CampaignVersionRepository;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.domain.MarketingEligibility;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.customer.service.MarketingEligibilityService;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.webhook.domain.WebhookProviderEvent;
import com.whatsflow.webhook.repository.WebhookProviderEventRepository;
import com.whatsflow.whatsapp.spi.WhatsAppProvider;
import com.whatsflow.whatsapp.service.WhatsAppBusinessProfileService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Generic JSON campaign flow engine. Transitions via option.nextNode — no hard-coded product ifs.
 */
@Service
public class CampaignFlowEngine {
    private static final Logger log = LoggerFactory.getLogger(CampaignFlowEngine.class);
    private static final ThreadLocal<Boolean> REPLY_DRIVEN_SEND = ThreadLocal.withInitial(() -> false);
    /** True while processing a queued campaign start (template → buttons in one run). */
    private static final ThreadLocal<Boolean> FLOW_START_SEND = ThreadLocal.withInitial(() -> false);

    private final CampaignRepository campaigns;
    private final CampaignVersionRepository versions;
    private final CampaignStateRepository states;
    private final CampaignExecutionRepository executions;
    private final CampaignRecipientRepository recipients;
    private final CampaignEventRepository events;
    private final CustomerRepository customers;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final CustomerTimelineService timeline;
    private final CampaignErrorRepository campaignErrors;
    private final WhatsAppProvider provider;
    private final WhatsAppProperties whatsApp;
    private final WhatsAppBusinessProfileService whatsAppProfile;
    private final WebhookProviderEventRepository providerEvents;
    private final ObjectMapper mapper;
    private final MarketingEligibilityService eligibility;

    @PersistenceContext
    private EntityManager entityManager;

    public CampaignFlowEngine(CampaignRepository campaigns, CampaignVersionRepository versions,
                              CampaignStateRepository states, CampaignExecutionRepository executions,
                              CampaignRecipientRepository recipients, CampaignEventRepository events,
                              CustomerRepository customers, ConversationRepository conversations,
                              MessageRepository messages, CustomerTimelineService timeline,
                              CampaignErrorRepository campaignErrors,
                              WhatsAppProvider provider, WhatsAppProperties whatsApp,
                              WhatsAppBusinessProfileService whatsAppProfile,
                              WebhookProviderEventRepository providerEvents, ObjectMapper mapper,
                              MarketingEligibilityService eligibility) {
        this.campaigns = campaigns;
        this.versions = versions;
        this.states = states;
        this.executions = executions;
        this.recipients = recipients;
        this.events = events;
        this.customers = customers;
        this.conversations = conversations;
        this.messages = messages;
        this.timeline = timeline;
        this.campaignErrors = campaignErrors;
        this.provider = provider;
        this.whatsApp = whatsApp;
        this.whatsAppProfile = whatsAppProfile;
        this.providerEvents = providerEvents;
        this.mapper = mapper;
        this.eligibility = eligibility;
    }

    @Transactional
    public CampaignVersion saveFlow(UUID campaignId, Map<String, Object> flow) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign c = requireCampaign(campaignId, tenantId);
        Map<String, Object> validation = validateFlow(flow);
        if (Boolean.FALSE.equals(validation.get("valid"))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, String.valueOf(validation.get("errors")));
        }
        try {
            String json = mapper.writeValueAsString(flow);
            List<CampaignVersion> existing = versions.findByTenantIdAndCampaignIdAndDeletedFalseOrderByVersionNoDesc(tenantId, campaignId);
            int next = existing.isEmpty() ? 1 : existing.get(0).getVersionNo() + 1;
            CampaignVersion v = new CampaignVersion();
            v.setTenantId(tenantId);
            v.setCampaignId(campaignId);
            v.setVersionNo(next);
            v.setFlowJson(json);
            v.setStatus("DRAFT");
            CampaignVersion saved = versions.save(v);
            // Do NOT store full flow in campaigns.tracking_params_json (H2 often VARCHAR(255)).
            // Flow lives in campaign_versions.flow_json.
            c.setTrackingParamsJson("{\"flowVersionId\":\"" + saved.getId() + "\",\"versionNo\":" + next + "}");
            campaigns.save(c);
            recordEvent(tenantId, campaignId, null, "FLOW_SAVED", "{\"version\":" + next + "}");
            return saved;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to save flow JSON");
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> validateFlow(Map<String, Object> flow) {
        List<String> errors = new ArrayList<>();
        if (flow == null) {
            return Map.of("valid", false, "errors", List.of("flow is required"));
        }
        String entry = str(flow.get("entryNode"));
        if (!StringUtils.hasText(entry)) errors.add("entryNode is required");
        Object nodesObj = flow.get("nodes");
        if (!(nodesObj instanceof List<?> nodes) || nodes.isEmpty()) {
            errors.add("nodes[] is required");
            return Map.of("valid", false, "errors", errors);
        }
        Set<String> ids = new HashSet<>();
        Set<String> nextRefs = new HashSet<>();
        Set<String> referenced = new HashSet<>();
        boolean hasEnd = false;
        for (Object o : nodes) {
            if (!(o instanceof Map<?, ?> n)) {
                errors.add("each node must be an object");
                continue;
            }
            String id = str(n.get("id"));
            String type = str(n.get("type")).toUpperCase(Locale.ROOT);
            if (!StringUtils.hasText(id)) errors.add("node.id required");
            if (!ids.add(id)) errors.add("duplicate node id: " + id);
            if (!StringUtils.hasText(type)) errors.add("node.type required for " + id);
            if ("END".equals(type)) hasEnd = true;
            if ("TEMPLATE".equals(type) && !StringUtils.hasText(str(n.get("templateName")))) {
                errors.add("TEMPLATE node requires templateName: " + id);
            }
            if ("CTA".equals(type) && !StringUtils.hasText(str(n.get("url")))) {
                errors.add("CTA node requires url: " + id);
            }
            if (!Set.of("MESSAGE", "TEXT", "BUTTON", "LIST", "TEMPLATE", "WAIT_FOR_REPLY",
                    "BRANCH", "CONDITION", "PRODUCT", "CTA", "END").contains(type)) {
                errors.add("unsupported node type " + type + " on " + id);
            }
            String body = firstNonBlank(str(n.get("body")), str(n.get("text")), str(n.get("message")));
            if (!"END".equals(type) && !"TEMPLATE".equals(type) && !StringUtils.hasText(body)
                    && !("WAIT_FOR_REPLY".equals(type) && n.get("acceptAny") instanceof Boolean b && b)) {
                errors.add("node requires body/text for " + id);
            }
            Object opts = n.get("options");
            if (opts instanceof List<?> list) {
                if (list.isEmpty()) errors.add("options[] must not be empty on " + id);
                for (Object op : list) {
                    if (op instanceof Map<?, ?> opt) {
                        String next = str(opt.get("nextNode"));
                        if (!StringUtils.hasText(next)) errors.add("option.nextNode required on " + id);
                        else nextRefs.add(next);
                        if (!StringUtils.hasText(str(opt.get("title")))) {
                            errors.add("option.title required on " + id);
                        }
                    }
                }
            }
            String next = str(n.get("nextNode"));
            if (StringUtils.hasText(next)) nextRefs.add(next);
        }
        if (StringUtils.hasText(entry) && !ids.contains(entry)) errors.add("entryNode not found: " + entry);
        for (String ref : nextRefs) {
            if (!ids.contains(ref)) errors.add("broken nextNode: " + ref);
            referenced.add(ref);
        }
        if (!hasEnd) errors.add("at least one END node is required");
        for (String id : ids) {
            if (!id.equals(entry) && !referenced.contains(id) && !isEndNode(nodes, id)) {
                errors.add("orphan node (unreachable): " + id);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("valid", errors.isEmpty());
        out.put("errors", errors);
        out.put("nodeCount", ids.size());
        return out;
    }

    private boolean isEndNode(List<?> nodes, String id) {
        for (Object o : nodes) {
            if (o instanceof Map<?, ?> n && id.equals(str(n.get("id")))) {
                return "END".equalsIgnoreCase(str(n.get("type")));
            }
        }
        return false;
    }

    @Transactional
    public CampaignVersion publish(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        List<CampaignVersion> list = versions.findByTenantIdAndCampaignIdAndDeletedFalseOrderByVersionNoDesc(tenantId, campaignId);
        if (list.isEmpty()) throw new BusinessException(ErrorCode.VALIDATION_ERROR, "No flow version to publish");
        CampaignVersion latest = list.get(0);
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> flow = mapper.readValue(latest.getFlowJson(), Map.class);
            Map<String, Object> v = validateFlow(flow);
            if (Boolean.FALSE.equals(v.get("valid"))) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, String.valueOf(v.get("errors")));
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid flow JSON");
        }
        latest.setStatus("PUBLISHED");
        latest.setPublishedAt(Instant.now());
        versions.save(latest);
        Campaign c = requireCampaign(campaignId, tenantId);
        c.setStatus("PUBLISHED");
        campaigns.save(c);
        recordEvent(tenantId, campaignId, null, "FLOW_PUBLISHED", "{\"versionId\":\"" + latest.getId() + "\"}");
        return latest;
    }

    @Transactional
    public Map<String, Object> start(UUID campaignId, List<UUID> customerIds, String idempotencyKey, boolean confirmReal) {
        return start(campaignId, customerIds, idempotencyKey, confirmReal, false);
    }

    @Transactional
    public Map<String, Object> start(UUID campaignId, List<UUID> customerIds, String idempotencyKey,
                                     boolean confirmReal, boolean processNow) {
        UUID tenantId = TenantContext.requireTenantId();
        Campaign campaign = requireCampaign(campaignId, tenantId);
        CampaignVersion version = versions
                .findFirstByTenantIdAndCampaignIdAndStatusAndDeletedFalseOrderByVersionNoDesc(tenantId, campaignId, "PUBLISHED")
                .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_RULE, "Publish a flow version before start"));

        if ("meta".equalsIgnoreCase(provider.id()) && !confirmReal) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "REAL Meta mode requires confirmReal=true (explicit TEST CAMPAIGN confirmation)");
        }
        if ("meta".equalsIgnoreCase(provider.id()) && confirmReal) {
            whatsAppProfile.assertMetaReadyToSend();
        }

        if (StringUtils.hasText(idempotencyKey)) {
            Optional<CampaignExecution> existingExec = executions.findByTenantIdAndIdempotencyKeyAndDeletedFalse(
                    tenantId, idempotencyKey);
            if (existingExec.isPresent()) {
                log.info("CAMPAIGN_EXECUTION campaign={} event=START_IDEMPOTENT key={}", campaignId, idempotencyKey);
                return buildStartResponse(campaignId, version.getId(), existingExec.get(), List.of());
            }
        }

        CampaignExecution exec = new CampaignExecution();
        exec.setTenantId(tenantId);
        exec.setCampaignId(campaignId);
        exec.setStatus("RUNNING");
        exec.setIdempotencyKey(idempotencyKey);
        exec.setStartedAt(Instant.now());
        exec = executions.save(exec);

        campaign.setStatus("RUNNING");
        campaigns.save(campaign);
        touchCampaign(tenantId, campaignId);
        clearCampaignErrors(tenantId, campaignId);

        List<Map<String, Object>> started = new ArrayList<>();
        for (UUID customerId : customerIds) {
            Customer customer = customers.findById(customerId)
                    .filter(c -> tenantId.equals(c.getTenantId()) && !c.isDeleted())
                    .orElseThrow(() -> new NotFoundException("Customer not found: " + customerId));
            Map<String, Object> decision = eligibility.evaluate(customer);
            if (MarketingEligibility.ACTION_SKIP.equals(decision.get("action"))) {
                Map<String, Object> skipped = new LinkedHashMap<>();
                skipped.put("status", "SKIPPED");
                skipped.put("customerId", customerId);
                skipped.put("mobile", customer.getMobileE164());
                skipped.put("name", customer.getName());
                skipped.put("marketingEligibility", decision.get("status"));
                skipped.put("skipReason", decision.get("skipReason"));
                skipped.put("errorCode", decision.get("errorCode"));
                skipped.put("error", Objects.toString(decision.get("reason"),
                        Objects.toString(decision.get("skipReason"), "skipped")));
                skipped.put("metaDisclaimer", MarketingEligibility.META_DISCLAIMER);
                recipients.findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(tenantId, campaignId, customerId)
                        .ifPresentOrElse(r -> {
                            r.setStatus("SKIPPED");
                            r.setErrorCode(Objects.toString(decision.get("errorCode"), "SKIPPED"));
                            r.setFailureReason(Objects.toString(skipped.get("error"), "skipped"));
                            recipients.save(r);
                        }, () -> {
                            CampaignRecipient r = new CampaignRecipient();
                            r.setTenantId(tenantId);
                            r.setCampaignId(campaignId);
                            r.setCustomerId(customerId);
                            r.setPhoneNumber(customer.getMobileE164());
                            r.setStatus("SKIPPED");
                            r.setErrorCode(Objects.toString(decision.get("errorCode"), "SKIPPED"));
                            r.setFailureReason(Objects.toString(skipped.get("error"), "skipped"));
                            recipients.save(r);
                        });
                started.add(skipped);
                continue;
            }

            Optional<CampaignState> alreadyActive = states.findFirstByTenantIdAndCampaignIdAndCustomerIdAndStateInAndDeletedFalse(
                    tenantId, campaignId, customerId, List.of("RUNNING", "QUEUED"));
            if (alreadyActive.isPresent()) {
                log.warn("CAMPAIGN_EXECUTION campaign={} customer={} event=START_REQUEUE priorState={}",
                        campaignId, customerId, alreadyActive.get().getState());
            }

            cancelActiveStatesForResend(tenantId, campaignId, customerId);

            CampaignRecipient recipient = recipients.findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(
                            tenantId, campaignId, customerId)
                    .orElseGet(() -> {
                        CampaignRecipient r = new CampaignRecipient();
                        r.setTenantId(tenantId);
                        r.setCampaignId(campaignId);
                        r.setCustomerId(customerId);
                        r.setPhoneNumber(customer.getMobileE164());
                        r.setStatus("QUEUED");
                        return recipients.save(r);
                    });
            if (!"QUEUED".equalsIgnoreCase(recipient.getStatus())) {
                recipient.setStatus("QUEUED");
                recipients.save(recipient);
            }
            recipient.setFailureReason(null);
            recipient.setErrorCode(null);
            recipients.save(recipient);

            CampaignState state = new CampaignState();
            state.setTenantId(tenantId);
            state.setCampaignId(campaignId);
            state.setCampaignVersionId(version.getId());
            state.setExecutionId(exec.getId());
            state.setCustomerId(customerId);
            state.setState("QUEUED");
            state.setLastActivityAt(Instant.now());
            state = states.save(state);

            timeline.record(tenantId, customerId, "CAMPAIGN_STARTED", campaignId,
                    "Flow campaign started: " + campaign.getName());
            recordEvent(tenantId, campaignId, customerId, "CAMPAIGN_STARTED",
                    "{\"stateId\":\"" + state.getId() + "\"}");

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("status", "QUEUED");
            row.put("customerId", customerId);
            row.put("stateId", state.getId());
            row.put("mobile", customer.getMobileE164());
            row.put("name", customer.getName());

            if (processNow) {
                entityManager.flush();
                try {
                    Map<String, Object> sent = advanceToEntryAndRun(version, state, customer);
                    row.put("status", Objects.toString(sent.get("status"), "SENT"));
                    row.put("nodeId", sent.get("nodeId"));
                    row.put("wamid", sent.get("wamid"));
                    row.put("hint", sent.get("hint"));
                } catch (Exception ex) {
                    log.warn("CAMPAIGN_EXECUTION campaign={} customer={} event=PROCESS_NOW_FAILED error={}",
                            campaignId, customerId, ex.getMessage());
                    fail(state, ex.getMessage());
                    row.put("status", "FAILED");
                    row.put("error", Objects.toString(ex.getMessage(), "send failed"));
                }
            }
            started.add(row);
        }

        Map<String, Object> result = buildStartResponse(campaignId, version.getId(), exec, started);
        long processed = started.stream()
                .filter(m -> !List.of("QUEUED", "FAILED", "SKIPPED").contains(String.valueOf(m.get("status"))))
                .count();
        long failed = started.stream().filter(m -> "FAILED".equals(m.get("status"))).count();
        result.put("processedNow", processNow ? processed + failed : 0);
        result.put("processNow", processNow);
        result.put("failedNow", failed);
        return result;
    }

    private Map<String, Object> buildStartResponse(UUID campaignId, UUID versionId, CampaignExecution exec,
                                                   List<Map<String, Object>> started) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("campaignId", campaignId);
        out.put("executionId", exec.getId());
        out.put("versionId", versionId);
        out.put("provider", provider.id());
        out.put("started", started.size());
        out.put("queued", started.stream().filter(m -> "QUEUED".equals(m.get("status"))).count());
        out.put("skipped", started.stream().filter(m -> "SKIPPED".equals(m.get("status"))).count());
        out.put("recipients", started);
        out.put("message", processNowHint());
        return out;
    }

    private static String processNowHint() {
        return "Recipients queued — pass processNow=true on /flow/start to send immediately";
    }

    /** Add a customer to an existing campaign audience (same flow JSON). */
    @Transactional
    public Map<String, Object> addRecipient(UUID campaignId, String name, String mobile) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        Customer customer = upsertCustomerByMobile(tenantId, name, mobile);
        if (!customer.isOptedIn()) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Opted-out customers can never be selected for a campaign");
        }
        CampaignRecipient recipient = recipients.findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(
                        tenantId, campaignId, customer.getId())
                .orElseGet(() -> {
                    CampaignRecipient r = new CampaignRecipient();
                    r.setTenantId(tenantId);
                    r.setCampaignId(campaignId);
                    r.setCustomerId(customer.getId());
                    r.setPhoneNumber(customer.getMobileE164());
                    r.setStatus("QUEUED");
                    return recipients.save(r);
                });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("customerId", customer.getId());
        out.put("recipientId", recipient.getId());
        out.put("name", customer.getName());
        out.put("mobile", customer.getMobileE164());
        out.put("status", recipient.getStatus());
        return out;
    }

    @Transactional
    public Map<String, Object> removeRecipient(UUID campaignId, String mobile) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        if (!StringUtils.hasText(mobile)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "mobile is required");
        }
        String digits = mobile.replaceAll("[^0-9]", "");
        List<CampaignRecipient> list = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        CampaignRecipient match = list.stream()
                .filter(r -> r.getPhoneNumber() != null
                        && r.getPhoneNumber().replaceAll("[^0-9]", "").endsWith(digits.substring(Math.max(0, digits.length() - 10))))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Recipient not found on this campaign: " + mobile));
        match.setDeleted(true);
        recipients.save(match);
        cancelActiveStatesForResend(tenantId, campaignId, match.getCustomerId());
        return Map.of(
                "removed", true,
                "recipientId", match.getId(),
                "customerId", match.getCustomerId(),
                "mobile", Objects.toString(match.getPhoneNumber(), ""));
    }

    public List<CampaignError> listFlowErrors(UUID campaignId) {
        return campaignErrors.findByTenantIdAndCampaignIdAndDeletedFalse(
                TenantContext.requireTenantId(), campaignId);
    }

    private void cancelActiveStatesForResend(UUID tenantId, UUID campaignId, UUID customerId) {
            for (String prior : List.of("QUEUED", "RUNNING", "WAITING_FOR_REPLY", "PAUSED", "COMPLETED", "FAILED", "AWAITING_TEMPLATE_DELIVERY")) {
            for (CampaignState stale : states.findByTenantIdAndCampaignIdAndCustomerIdAndStateAndDeletedFalse(
                    tenantId, campaignId, customerId, prior)) {
                stale.setState("CANCELLED");
                stale.setLastActivityAt(Instant.now());
                states.save(stale);
            }
        }
    }

    private void cancelStaleQueuedStates(UUID tenantId, UUID campaignId, UUID customerId) {
        for (CampaignState stale : states.findByTenantIdAndCampaignIdAndCustomerIdAndStateAndDeletedFalse(
                tenantId, campaignId, customerId, "QUEUED")) {
            stale.setState("CANCELLED");
            stale.setLastActivityAt(Instant.now());
            states.save(stale);
        }
    }

    /** Called by CampaignScheduler — does not send from controller. */
    @Transactional
    public int processQueuedFlowStates(int batchSize) {
        entityManager.flush();
        List<CampaignState> queued = states.findTop50ByStateAndDeletedFalseOrderByLastActivityAtAsc("QUEUED");
        int processed = 0;
        Instant now = Instant.now();
        for (CampaignState state : queued) {
            if (processed >= batchSize) break;
            if (states.claimQueued(state.getId(), now) == 0) {
                continue;
            }
            UUID priorTenant = TenantContext.getTenantId().orElse(null);
            try {
                TenantContext.setTenantId(state.getTenantId());
                state = states.findById(state.getId()).orElse(state);
                CampaignVersion version = versions.findByIdAndTenantIdAndDeletedFalse(state.getCampaignVersionId(), state.getTenantId())
                        .orElse(null);
                Customer customer = customers.findById(state.getCustomerId()).orElse(null);
                if (version == null || customer == null || customer.isDeleted()) {
                    fail(state, "Missing version or customer");
                    continue;
                }
                if (isCampaignPaused(state.getTenantId(), state.getCampaignId())) {
                    state.setState("PAUSED");
                    states.save(state);
                    continue;
                }
                advanceToEntryAndRun(version, state, customer);
                processed++;
            } catch (Exception ex) {
                log.warn("Flow worker failed state={}: {}", state.getId(), ex.getMessage());
                fail(state, ex.getMessage());
            } finally {
                if (priorTenant != null) {
                    TenantContext.setTenantId(priorTenant);
                } else {
                    TenantContext.clear();
                }
            }
        }
        processed += processAwaitingTemplateDeliveries(Math.max(1, batchSize - processed), 12);
        return processed;
    }

    /** Meta webhook: template delivered → send Welcome buttons (outbound-only, no customer Hi). */
    @Transactional
    public void onOutboundMessageStatus(UUID tenantId, Message message, String deliveryStatus) {
        if (tenantId == null || message == null || !StringUtils.hasText(message.getWaMessageId())) {
            return;
        }
        String normalized = deliveryStatus == null ? "" : deliveryStatus.toUpperCase(Locale.ROOT);
        if ("DELIVERED".equals(normalized) || "READ".equals(normalized)) {
            advanceAfterTemplateDelivery(tenantId, message.getWaMessageId());
        } else if ("FAILED".equals(normalized)) {
            failAwaitingTemplateDelivery(tenantId, message.getWaMessageId(), message.getMetaErrorsJson());
        }
    }

    /** Fallback when DELIVERED webhook is slow — still outbound-only after template send. */
    @Transactional
    public int processAwaitingTemplateDeliveries(int batchSize, int minAgeSeconds) {
        Instant cutoff = Instant.now().minus(Math.max(0, minAgeSeconds), ChronoUnit.SECONDS);
        List<CampaignState> waiting = states.findTop20ByStateAndLastActivityAtBeforeAndDeletedFalseOrderByLastActivityAtAsc(
                "AWAITING_TEMPLATE_DELIVERY", cutoff);
        int advanced = 0;
        for (CampaignState state : waiting) {
            if (advanced >= batchSize) break;
            if (!StringUtils.hasText(state.getLastProviderMessageId())) continue;
            log.info("CAMPAIGN_EXECUTION state={} event=AWAITING_FALLBACK next={}",
                    state.getId(), state.getCurrentNodeId());
            advanceAfterTemplateDelivery(state.getTenantId(), state.getLastProviderMessageId());
            advanced++;
        }
        return advanced;
    }

    private void advanceAfterTemplateDelivery(UUID tenantId, String templateWamid) {
        states.findFirstByTenantIdAndLastProviderMessageIdAndStateAndDeletedFalse(
                        tenantId, templateWamid, "AWAITING_TEMPLATE_DELIVERY")
                .ifPresent(state -> {
                    Customer customer = customers.findById(state.getCustomerId()).orElse(null);
                    CampaignVersion version = versions.findByIdAndTenantIdAndDeletedFalse(
                            state.getCampaignVersionId(), tenantId).orElse(null);
                    if (customer == null || customer.isDeleted() || version == null) {
                        fail(state, "Missing customer or version for template follow-up");
                        return;
                    }
                    if (isCampaignPaused(tenantId, state.getCampaignId())) {
                        state.setState("PAUSED");
                        states.save(state);
                        return;
                    }
                    JsonNode flow = readFlow(version);
                    JsonNode nextNode = findNode(flow, state.getCurrentNodeId());
                    if (nextNode == null) {
                        fail(state, "Next node missing after template: " + state.getCurrentNodeId());
                        return;
                    }
                    FLOW_START_SEND.set(true);
                    try {
                        state.setState("RUNNING");
                        state.setLastActivityAt(Instant.now());
                        states.save(state);
                        executeNode(version, state, customer, nextNode);
                    } finally {
                        FLOW_START_SEND.remove();
                    }
                });
    }

    private void failAwaitingTemplateDelivery(UUID tenantId, String templateWamid, String metaErrors) {
        states.findFirstByTenantIdAndLastProviderMessageIdAndStateAndDeletedFalse(
                        tenantId, templateWamid, "AWAITING_TEMPLATE_DELIVERY")
                .ifPresent(state -> {
                    String reason = StringUtils.hasText(metaErrors)
                            ? metaErrors
                            : "Template delivery failed";
                    fail(state, reason.length() > 900 ? reason.substring(0, 900) : reason);
                });
    }

    @Transactional
    public int resumePausedStates(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        List<CampaignState> paused = states.findByTenantIdAndCampaignIdAndStateAndDeletedFalse(tenantId, campaignId, "PAUSED");
        int resumed = 0;
        for (CampaignState state : paused) {
            CampaignVersion version = versions.findByIdAndTenantIdAndDeletedFalse(state.getCampaignVersionId(), tenantId)
                    .orElse(null);
            Customer customer = customers.findById(state.getCustomerId()).orElse(null);
            if (version == null || customer == null) continue;
            JsonNode flow = readFlow(version);
            JsonNode node = findNode(flow, state.getCurrentNodeId());
            if (node == null) continue;
            String nodeId = text(node, "id");
            if (nodeId.equals(state.getLastSentNodeId()) && StringUtils.hasText(state.getLastProviderMessageId())) {
                state.setState("WAITING_FOR_REPLY");
                state.setLastActivityAt(Instant.now());
                states.save(state);
            } else {
                state.setState("RUNNING");
                states.save(state);
                executeNode(version, state, customer, node);
            }
            resumed++;
        }
        return resumed;
    }

    @Transactional
    public boolean handleInboundReply(UUID tenantId, Customer customer, String replyText, String providerEventId,
                                      UUID inboundMessageId) {
        if (StringUtils.hasText(providerEventId) && providerEvents.existsByProviderEventIdAndDeletedFalse(providerEventId)) {
            log.info("CAMPAIGN_EXECUTION skip duplicate providerEventId={}", providerEventId);
            return true;
        }
        if (StringUtils.hasText(providerEventId)) {
            WebhookProviderEvent pe = new WebhookProviderEvent();
            pe.setTenantId(tenantId);
            pe.setProviderEventId(providerEventId);
            pe.setEventType("inbound_reply");
            pe.setProcessedAt(Instant.now());
            providerEvents.save(pe);
        }

        Optional<CampaignState> waiting = findActiveWaitingState(tenantId, customer.getId());
        if (waiting.isEmpty()) {
            log.info("CAMPAIGN_EXECUTION customer={} event=INBOUND_NO_WAITING_REPLY reply={}",
                    customer.getId(), replyText);
            return false;
        }
        CampaignState state = waiting.get();
        if (isCampaignPaused(tenantId, state.getCampaignId())) {
            log.info("CAMPAIGN_EXECUTION campaign={} customer={} event=PAUSED_SKIP inbound ignored",
                    state.getCampaignId(), customer.getId());
            return true;
        }

        CampaignVersion version = versions.findByIdAndTenantIdAndDeletedFalse(state.getCampaignVersionId(), tenantId)
                .orElseThrow(() -> new NotFoundException("Campaign version not found"));
        JsonNode flow = readFlow(version);
        JsonNode node = findNode(flow, state.getCurrentNodeId());
        if (node == null) {
            fail(state, "Current node missing: " + state.getCurrentNodeId());
            return true;
        }

        if (needsResendCurrentNode(state, node)) {
            log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=RESEND_PENDING_NODE",
                    state.getCampaignId(), customer.getId(), state.getCurrentNodeId());
            state.setFailureReason(null);
            states.save(state);
            REPLY_DRIVEN_SEND.set(true);
            try {
                executeNode(version, state, customer, node);
            } finally {
                REPLY_DRIVEN_SEND.remove();
            }
            if (!isInteractiveReply(replyText)) {
                return true;
            }
        }

        JsonNode matched = matchOption(node.path("options"), replyText);
        if (matched == null && node.path("acceptAny").asBoolean(false)) {
            // Any customer reply opens/continues the session (needed after Meta template)
            String anyNext = firstNonBlank(text(node, "nextNode"), text(node, "defaultNextNode"));
            if (StringUtils.hasText(anyNext)) {
                matched = mapper.createObjectNode().put("title", replyText).put("nextNode", anyNext);
            }
        }
        if (matched == null) {
            timeline.record(tenantId, customer.getId(), "CAMPAIGN_UNMATCHED_REPLY", state.getCampaignId(),
                    "Unmatched reply: " + replyText);
            recordEvent(tenantId, state.getCampaignId(), customer.getId(), "UNMATCHED_REPLY",
                    "{\"reply\":\"" + escape(replyText) + "\",\"node\":\"" + state.getCurrentNodeId() + "\"}");
            // Re-prompt briefly so customer knows what to type
            try {
                String hint = firstNonBlank(text(node, "unmatchedHint"),
                        "Please reply with one of the options shown (e.g. Strength, Energy, or Focus).");
                provider.sendText(whatsApp.getPhoneNumberId(), whatsApp.getAccessToken(),
                        stripPlus(customer.getMobileE164()), hint);
            } catch (Exception ignored) {
                // keep waiting
            }
            return true;
        }

        String next = text(matched, "nextNode");
        String interest = text(matched, "interest");
        String product = text(matched, "productInterest");
        String title = text(matched, "title");

        state.setSelectedOption(title);
        state.setSelectedAt(Instant.now());
        if (StringUtils.hasText(interest)) state.setInterest(interest);
        if (StringUtils.hasText(product)) state.setProductInterest(product);
        state.setLastReplyId(inboundMessageId);
        state.setLastActivityAt(Instant.now());
        tagCustomer(customer, interest, product, state.getCampaignId(), version.getId());
        String timelineType = timelineEventForInterest(interest, product);
        timeline.record(tenantId, customer.getId(), timelineType, state.getCampaignId(),
                "Selected " + title + (StringUtils.hasText(product) ? (" → " + product) : ""));
        if (StringUtils.hasText(product)) {
            timeline.record(tenantId, customer.getId(), "PRODUCT_INTEREST", state.getCampaignId(),
                    "Product interest: " + product);
        }
        recordEvent(tenantId, state.getCampaignId(), customer.getId(), "OPTION_SELECTED",
                "{\"option\":\"" + escape(title) + "\",\"nextNode\":\"" + escape(next) + "\"}");
        log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=OPTION_SELECTED option={} messageId={}",
                state.getCampaignId(), customer.getId(), state.getCurrentNodeId(), title, inboundMessageId);

        if (!StringUtils.hasText(next)) {
            complete(state);
            return true;
        }
        Instant now = Instant.now();
        if (states.claimWaitingReply(state.getId(), now) == 0) {
            log.info("CAMPAIGN_EXECUTION campaign={} customer={} event=INBOUND_SKIP reason=already_processing",
                    state.getCampaignId(), customer.getId());
            return true;
        }
        state = states.findById(state.getId()).orElse(state);
        state.setCurrentNodeId(next);
        state.setState("RUNNING");
        states.save(state);
        REPLY_DRIVEN_SEND.set(true);
        try {
            executeNode(version, state, customer, findNode(flow, next));
        } finally {
            REPLY_DRIVEN_SEND.remove();
        }
        return true;
    }

    private Optional<CampaignState> findActiveWaitingState(UUID tenantId, UUID customerId) {
        List<CampaignState> waiting = states.findByTenantIdAndCustomerIdAndStateAndDeletedFalseOrderByLastActivityAtDesc(
                tenantId, customerId, "WAITING_FOR_REPLY");
        Optional<CampaignState> runningCampaign = waiting.stream()
                .filter(s -> campaigns.findByIdAndTenantIdAndDeletedFalse(s.getCampaignId(), tenantId)
                        .map(c -> "RUNNING".equalsIgnoreCase(c.getStatus()))
                        .orElse(false))
                .findFirst();
        if (runningCampaign.isPresent()) {
            return runningCampaign;
        }
        return waiting.stream()
                .filter(s -> isActiveFlowCampaign(tenantId, s.getCampaignId()))
                .findFirst();
    }

    private boolean isActiveFlowCampaign(UUID tenantId, UUID campaignId) {
        return campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId)
                .map(c -> {
                    String st = c.getStatus() == null ? "" : c.getStatus().toUpperCase(Locale.ROOT);
                    return "RUNNING".equals(st) || "PUBLISHED".equals(st) || "PAUSED".equals(st);
                })
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> flowAnalytics(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        List<CampaignState> all = states.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        List<CampaignRecipient> recips = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        long sent = recips.stream().filter(r -> List.of("SENT", "DELIVERED", "READ").contains(r.getStatus())).count();
        long delivered = recips.stream().filter(r -> List.of("DELIVERED", "READ").contains(r.getStatus())).count();
        long read = recips.stream().filter(r -> "READ".equals(r.getStatus())).count();
        long replies = recips.stream().filter(CampaignRecipient::isReplyReceived).count();
        long failed = recips.stream().filter(r -> "FAILED".equalsIgnoreCase(r.getStatus())).count();
        long ctaClicks = events.findByTenantIdAndCampaignIdAndDeletedFalseOrderByEventTimeDesc(tenantId, campaignId).stream()
                .filter(e -> "CTA_SENT".equals(e.getEventType()) || "CTA_CLICKED".equals(e.getEventType())).count();
        long leadCount = recips.stream().filter(r -> r.getLeadId() != null).count();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalAudience", all.size());
        out.put("total", all.size());
        out.put("queued", all.stream().filter(s -> "QUEUED".equals(s.getState())).count());
        out.put("waiting", all.stream().filter(s -> "WAITING_FOR_REPLY".equals(s.getState())).count());
        out.put("completed", all.stream().filter(s -> "COMPLETED".equals(s.getState())).count());
        out.put("failed", all.stream().filter(s -> "FAILED".equals(s.getState())).count());
        out.put("strength", states.countByTenantIdAndCampaignIdAndInterestIgnoreCaseAndDeletedFalse(tenantId, campaignId, "STRENGTH"));
        out.put("energy", states.countByTenantIdAndCampaignIdAndInterestIgnoreCaseAndDeletedFalse(tenantId, campaignId, "ENERGY"));
        out.put("focus", states.countByTenantIdAndCampaignIdAndInterestIgnoreCaseAndDeletedFalse(tenantId, campaignId, "FOCUS"));
        out.put("overall", states.countByTenantIdAndCampaignIdAndInterestIgnoreCaseAndDeletedFalse(tenantId, campaignId, "OVERALL"));
        out.put("paused", all.stream().filter(s -> "PAUSED".equals(s.getState())).count());
        out.put("sent", sent);
        out.put("delivered", delivered);
        out.put("read", read);
        out.put("replies", replies);
        out.put("responseRate", sent > 0 ? (double) replies / sent : 0.0);
        out.put("ctaClicks", ctaClicks);
        out.put("leads", leadCount);
        Map<String, Long> elig = eligibilityCounts(tenantId, recips);
        out.put("waitingForReply", all.stream().filter(s -> "WAITING_FOR_REPLY".equals(s.getState())).count());
        out.put("eligible", elig.getOrDefault(MarketingEligibility.ELIGIBLE, 0L));
        out.put("waitingForEngagement", elig.getOrDefault(MarketingEligibility.WAITING_FOR_ENGAGEMENT, 0L));
        out.put("temporarilyBlocked", elig.getOrDefault(MarketingEligibility.TEMPORARILY_BLOCKED, 0L));
        out.put("optedOut", elig.getOrDefault(MarketingEligibility.OPTED_OUT, 0L));
        long code131049 = recips.stream().filter(r -> "131049".equals(r.getErrorCode())
                || (r.getFailureReason() != null && r.getFailureReason().contains("131049"))).count();
        out.put("count131049", code131049);
        out.put("skipped", recips.stream().filter(r -> "SKIPPED".equalsIgnoreCase(r.getStatus())).count());
        out.put("audience", recips.isEmpty() ? all.size() : recips.size());
        long eligibleDelivered = 0, eligibleSent = 0, restrictedSent = 0, restrictedDelivered = 0;
        for (CampaignRecipient r : recips) {
            Customer c = customers.findByIdAndTenantIdAndDeletedFalse(r.getCustomerId(), tenantId).orElse(null);
            String st = c == null ? "" : MarketingEligibility.normalize(c.getMarketingEligibility(), c.isOptedIn());
            boolean deliveredOk = List.of("DELIVERED", "READ").contains(r.getStatus());
            boolean sentOk = List.of("SENT", "DELIVERED", "READ").contains(r.getStatus());
            if (MarketingEligibility.ELIGIBLE.equals(st)) {
                if (sentOk) eligibleSent++;
                if (deliveredOk) eligibleDelivered++;
            }
            if (MarketingEligibility.TEMPORARILY_BLOCKED.equals(st) || "131049".equals(r.getErrorCode())) {
                restrictedSent++;
                if (deliveredOk) restrictedDelivered++;
            }
        }
        out.put("deliveryRateEligible", eligibleSent > 0 ? (double) eligibleDelivered / eligibleSent : 0.0);
        out.put("deliveryRateRestricted", restrictedSent > 0 ? (double) restrictedDelivered / restrictedSent : 0.0);
        out.put("replyRateEligible", eligibleSent > 0 ? (double) replies / eligibleSent : 0.0);
        out.put("metaDisclaimer", MarketingEligibility.META_DISCLAIMER);
        return out;
    }

    private Map<String, Long> eligibilityCounts(UUID tenantId, List<CampaignRecipient> recips) {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put(MarketingEligibility.ELIGIBLE, 0L);
        counts.put(MarketingEligibility.WAITING_FOR_ENGAGEMENT, 0L);
        counts.put(MarketingEligibility.TEMPORARILY_BLOCKED, 0L);
        counts.put(MarketingEligibility.OPTED_OUT, 0L);
        for (CampaignRecipient r : recips) {
            customers.findByIdAndTenantIdAndDeletedFalse(r.getCustomerId(), tenantId).ifPresent(c -> {
                String st = MarketingEligibility.normalize(c.getMarketingEligibility(), c.isOptedIn());
                counts.merge(st, 1L, Long::sum);
            });
        }
        return counts;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> campaignEligibility(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        List<CampaignRecipient> recips = recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        List<Customer> audience = new ArrayList<>();
        for (CampaignRecipient r : recips) {
            customers.findByIdAndTenantIdAndDeletedFalse(r.getCustomerId(), tenantId).ifPresent(audience::add);
        }
        if (audience.isEmpty()) {
            audience.addAll(customers.findByTenantIdAndDeletedFalse(tenantId,
                    org.springframework.data.domain.PageRequest.of(0, 50)).getContent());
        }
        List<Map<String, Object>> preview = eligibility.previewAudience(audience);
        long willSend = preview.stream().filter(p -> Boolean.TRUE.equals(p.get("willSend"))).count();
        long willSkip = preview.size() - willSend;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("campaignId", campaignId);
        out.put("audience", preview.size());
        out.put("willSend", willSend);
        out.put("willSkip", willSkip);
        out.put("recipients", preview);
        out.put("restricted", preview.stream()
                .filter(p -> MarketingEligibility.TEMPORARILY_BLOCKED.equals(p.get("status")))
                .toList());
        out.put("metaDisclaimer", MarketingEligibility.META_DISCLAIMER);
        return out;
    }

    @Transactional
    public Map<String, Object> checkCampaignEligibility(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        for (CampaignRecipient r : recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId)) {
            customers.findByIdAndTenantIdAndDeletedFalse(r.getCustomerId(), tenantId)
                    .ifPresent(c -> eligibility.check(c.getId()));
        }
        return campaignEligibility(campaignId);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> restrictedRecipients(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (CampaignRecipient r : recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId)) {
            customers.findByIdAndTenantIdAndDeletedFalse(r.getCustomerId(), tenantId).ifPresent(c -> {
                String st = MarketingEligibility.normalize(c.getMarketingEligibility(), c.isOptedIn());
                if (MarketingEligibility.TEMPORARILY_BLOCKED.equals(st) || "131049".equals(r.getErrorCode())) {
                    Map<String, Object> row = eligibility.snapshot(c);
                    row.put("campaignStatus", r.getStatus());
                    row.put("errorCode", r.getErrorCode());
                    out.add(row);
                }
            });
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> exportRecipients(UUID campaignId) {
        UUID tenantId = TenantContext.requireTenantId();
        requireCampaign(campaignId, tenantId);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (CampaignRecipient r : recipients.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId)) {
            Customer c = customers.findByIdAndTenantIdAndDeletedFalse(r.getCustomerId(), tenantId).orElse(null);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("customer", c == null ? "" : c.getName());
            row.put("mobile", r.getPhoneNumber());
            row.put("consent", c != null && c.isOptedIn() ? "OPTED_IN" : "OPTED_OUT");
            row.put("marketingEligibility", c == null ? "" : MarketingEligibility.normalize(c.getMarketingEligibility(), c.isOptedIn()));
            row.put("eligibilityReason", c == null ? "" : c.getLastRestrictedReason());
            row.put("campaignStatus", r.getStatus());
            row.put("messageStatus", r.getStatus());
            row.put("sentAt", r.getSentAt());
            row.put("deliveredAt", r.getDeliveredAt());
            row.put("readAt", r.getReadAt());
            row.put("repliedAt", r.getRepliedAt());
            row.put("metaErrorCode", r.getErrorCode());
            row.put("metaErrorMessage", r.getFailureReason());
            rows.add(row);
        }
        return rows;
    }

    private boolean isCampaignPaused(UUID tenantId, UUID campaignId) {
        return campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId)
                .map(c -> "PAUSED".equalsIgnoreCase(c.getStatus()))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getPublishedFlow(UUID tenantId, UUID campaignId) {
        requireCampaign(campaignId, tenantId);
        Optional<CampaignVersion> published = versions
                .findFirstByTenantIdAndCampaignIdAndStatusAndDeletedFalseOrderByVersionNoDesc(
                        tenantId, campaignId, "PUBLISHED");
        if (published.isPresent()) {
            return versionToFlowMap(published.get());
        }
        return getLatestFlow(tenantId, campaignId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getLatestFlow(UUID tenantId, UUID campaignId) {
        requireCampaign(campaignId, tenantId);
        List<CampaignVersion> list = versions.findByTenantIdAndCampaignIdAndDeletedFalseOrderByVersionNoDesc(tenantId, campaignId);
        if (list.isEmpty()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("flow", null);
            out.put("version", null);
            return out;
        }
        return versionToFlowMap(list.get(0));
    }

    private Map<String, Object> versionToFlowMap(CampaignVersion v) {
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            out.put("flow", mapper.readValue(v.getFlowJson(), Map.class));
        } catch (Exception e) {
            out.put("flow", null);
        }
        out.put("versionId", v.getId());
        out.put("versionNo", v.getVersionNo());
        out.put("status", v.getStatus());
        return out;
    }

    @Transactional(readOnly = true)
    public List<CampaignState> listStates(UUID tenantId, UUID campaignId) {
        return states.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
    }

    @Transactional
    public Map<String, Object> simulateReply(UUID campaignId, UUID customerId, String text) {
        if ("meta".equalsIgnoreCase(provider.id())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Simulate reply is disabled in Meta mode — Amit/Harish/Bharat must reply on their phone so Meta opens the 24h session.");
        }
        UUID tenantId = TenantContext.requireTenantId();
        Customer customer = customers.findById(customerId)
                .filter(c -> tenantId.equals(c.getTenantId()))
                .orElseThrow(() -> new NotFoundException("Customer not found"));
        boolean handled = handleInboundReply(tenantId, customer, text, "sim-" + UUID.randomUUID(), null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("handled", handled);
        out.put("campaignId", campaignId);
        out.put("customerId", customerId);
        out.put("text", text);
        states.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId).stream()
                .filter(s -> customerId.equals(s.getCustomerId()))
                .max(Comparator.comparing(CampaignState::getLastActivityAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .ifPresent(s -> {
                    out.put("state", s.getState());
                    out.put("currentNodeId", s.getCurrentNodeId());
                    out.put("interest", s.getInterest());
                    out.put("productInterest", s.getProductInterest());
                });
        return out;
    }

    private Map<String, Object> advanceToEntryAndRun(CampaignVersion version, CampaignState state, Customer customer) {
        JsonNode flow = readFlow(version);
        String entry = text(flow, "entryNode");
        if (!StringUtils.hasText(state.getCurrentNodeId())) {
            state.setCurrentNodeId(entry);
        }
        if (!"RUNNING".equals(state.getState())) {
            state.setState("RUNNING");
        }
        states.save(state);
        FLOW_START_SEND.set(true);
        try {
            return executeNode(version, state, customer, findNode(flow, state.getCurrentNodeId()));
        } finally {
            FLOW_START_SEND.remove();
        }
    }

    private Map<String, Object> executeNode(CampaignVersion version, CampaignState state, Customer customer, JsonNode node) {
        UUID tenantId = state.getTenantId();
        if (isCampaignPaused(tenantId, state.getCampaignId())) {
            state.setState("PAUSED");
            state.setLastActivityAt(Instant.now());
            states.save(state);
            return Map.of("status", "PAUSED", "customerId", customer.getId(),
                    "nodeId", state.getCurrentNodeId());
        }
        if (node == null) {
            fail(state, "Node not found");
            return Map.of("status", "FAILED", "customerId", customer.getId());
        }
        String type = text(node, "type").toUpperCase(Locale.ROOT);
        String nodeId = text(node, "id");
        log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=EXECUTE type={}",
                state.getCampaignId(), customer.getId(), nodeId, type);

        if ("END".equals(type)) {
            String endBody = firstNonBlank(text(node, "body"), text(node, "text"));
            if (StringUtils.hasText(endBody)) {
                try {
                    Map<String, Object> meta = provider.sendText(whatsApp.getPhoneNumberId(), whatsApp.getAccessToken(),
                            stripPlus(customer.getMobileE164()), endBody);
                    persistOutbound(tenantId, state, customer, endBody, "text", extractId(meta));
                } catch (Exception ex) {
                    log.warn("END node send failed campaign={} customer={}: {}", state.getCampaignId(), customer.getId(), ex.getMessage());
                }
            }
            complete(state);
            return Map.of("status", "COMPLETED", "nodeId", nodeId, "customerId", customer.getId());
        }

        String body = firstNonBlank(text(node, "body"), text(node, "text"), text(node, "message"));
        List<Map<String, String>> allOptions = optionsAsList(node.path("options"));
        List<Map<String, String>> buttons = optionsAsButtons(node.path("options"));
        boolean silentWait = "WAIT_FOR_REPLY".equals(type)
                && (node.path("silent").asBoolean(false) || node.path("acceptAny").asBoolean(false) && buttons.isEmpty());

        try {
            if (silentWait) {
                state.setState("WAITING_FOR_REPLY");
                state.setLastActivityAt(Instant.now());
                states.save(state);
                recordEvent(tenantId, state.getCampaignId(), customer.getId(), "WAITING_FOR_REPLY",
                        "{\"nodeId\":\"" + nodeId + "\",\"silent\":true}");
                log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=WAITING_FOR_REPLY",
                        state.getCampaignId(), customer.getId(), nodeId);
                return Map.of("status", "WAITING_FOR_REPLY", "nodeId", nodeId, "customerId", customer.getId());
            }

            if ("meta".equalsIgnoreCase(provider.id()) && requiresWhatsAppSession(type)
                    && !hasOpenWhatsAppSession(tenantId, customer, state)) {
                if (StringUtils.hasText(state.getLastSentNodeId())) {
                    return handleMetaSessionBlocked(state, customer, nodeId, null);
                }
                state.setState("WAITING_FOR_REPLY");
                state.setLastActivityAt(Instant.now());
                states.save(state);
                recordEvent(tenantId, state.getCampaignId(), customer.getId(), "SESSION_GATE_BLOCKED",
                        "{\"nodeId\":\"" + nodeId + "\",\"reason\":\"24h session not open\"}");
                log.warn("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=SESSION_GATE_BLOCKED type={}",
                        state.getCampaignId(), customer.getId(), nodeId, type);
                return Map.of("status", "SESSION_GATE_BLOCKED", "nodeId", nodeId, "customerId", customer.getId(),
                        "hint", "Meta blocked session message — ensure template from +91 95126 18333 was delivered first.");
            }

            if (alreadyDeliveredNode(state, nodeId)) {
                log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=SKIP_DUPLICATE_SEND",
                        state.getCampaignId(), customer.getId(), nodeId);
                return continueFlowAfterNode(version, state, customer, node, type, nodeId);
            }

            Map<String, Object> meta;
            String msgType;
            boolean useList = "LIST".equals(type) || allOptions.size() > 3;
            if (useList && !allOptions.isEmpty()) {
                meta = provider.sendInteractiveList(
                        whatsApp.getPhoneNumberId(), whatsApp.getAccessToken(),
                        stripPlus(customer.getMobileE164()), body,
                        firstNonBlank(text(node, "listButton"), "Choose"), allOptions);
                msgType = "interactive_list";
            } else if ("BUTTON".equals(type) || "LIST".equals(type) || ("WAIT_FOR_REPLY".equals(type) && !buttons.isEmpty())) {
                meta = provider.sendInteractiveButtons(
                        whatsApp.getPhoneNumberId(), whatsApp.getAccessToken(),
                        stripPlus(customer.getMobileE164()), body, buttons);
                msgType = "interactive";
            } else if ("TEMPLATE".equals(type)) {
                String template = firstNonBlank(text(node, "templateName"), "altitude_welcome_promo");
                meta = provider.sendTemplate(whatsApp.getPhoneNumberId(), whatsApp.getAccessToken(),
                        stripPlus(customer.getMobileE164()), template, "en", List.of(
                                Objects.toString(customer.getName(), "Friend"),
                                firstNonBlank(text(node, "promoCode"), "WELCOME20")));
                msgType = "template";
            } else {
                // MESSAGE, TEXT, CTA, PRODUCT, CONDITION fall through to text
                if ("CTA".equals(type) && StringUtils.hasText(text(node, "url"))) {
                    body = body + "\n" + text(node, "url");
                    timeline.record(tenantId, customer.getId(), "CTA_SENT", state.getCampaignId(),
                            "CTA: " + text(node, "url"));
                    recordEvent(tenantId, state.getCampaignId(), customer.getId(), "CTA_SENT",
                            "{\"nodeId\":\"" + nodeId + "\",\"url\":\"" + escape(text(node, "url")) + "\"}");
                }
                meta = provider.sendText(whatsApp.getPhoneNumberId(), whatsApp.getAccessToken(),
                        stripPlus(customer.getMobileE164()), body);
                msgType = "text";
            }

            String wamid = extractId(meta);
            Message msg = persistOutbound(tenantId, state, customer, body, msgType, wamid);
            state.setLastMessageId(msg.getId());
            state.setLastProviderMessageId(wamid);
            state.setLastSentNodeId(nodeId);
            state.setLastActivityAt(Instant.now());

            recipients.findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(
                            tenantId, state.getCampaignId(), customer.getId())
                    .ifPresent(r -> {
                        r.setStatus("SENT");
                        r.setWaMessageId(wamid);
                        r.setMessageId(msg.getId());
                        r.setSentAt(Instant.now());
                        r.setFailureReason(null);
                        recipients.save(r);
                    });

            timeline.record(tenantId, customer.getId(), "CAMPAIGN_MESSAGE_SENT", state.getCampaignId(),
                    "Node " + nodeId + ": " + (body == null ? "" : body.substring(0, Math.min(80, body.length()))));
            recordEvent(tenantId, state.getCampaignId(), customer.getId(), "MESSAGE_SENT",
                    "{\"nodeId\":\"" + nodeId + "\",\"wamid\":\"" + escape(wamid) + "\"}");
            log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=MESSAGE_SENT messageId={} providerMessageId={}",
                    state.getCampaignId(), customer.getId(), nodeId, msg.getId(), wamid);

            boolean wait = "BUTTON".equals(type) || "LIST".equals(type) || "WAIT_FOR_REPLY".equals(type)
                    || node.path("options").isArray() && !node.path("options").isEmpty();
            if (wait) {
                state.setState("WAITING_FOR_REPLY");
                states.save(state);
                return Map.of("status", "WAITING_FOR_REPLY", "nodeId", nodeId, "customerId", customer.getId(),
                        "messageId", msg.getId(), "wamid", Objects.toString(wamid, ""));
            }

            String next = text(node, "nextNode");
            if (!StringUtils.hasText(next)) {
                complete(state);
                return Map.of("status", "COMPLETED", "nodeId", nodeId, "customerId", customer.getId());
            }
            if ("TEMPLATE".equals(type) && "meta".equalsIgnoreCase(provider.id())) {
                String delivery = waitForMetaDelivery(wamid, 12);
                if ("FAILED".equals(delivery)) {
                    String reason = latestMetaError(wamid);
                    fail(state, reason);
                    return Map.of("status", "FAILED", "nodeId", nodeId, "error", reason,
                            "wamid", Objects.toString(wamid, ""), "customerId", customer.getId());
                }
            }
            state.setCurrentNodeId(next);
            state.setState("RUNNING");
            states.save(state);
            entityManager.flush();
            JsonNode flow = readFlow(version);
            return executeNode(version, state, customer, findNode(flow, next));
        } catch (Exception ex) {
            if (isMetaSessionBlockedError(ex.getMessage())) {
                return handleMetaSessionBlocked(state, customer, nodeId, ex);
            }
            persistSendError(state, customer, nodeId, ex);
            fail(state, ex.getMessage());
            return Map.of("status", "FAILED", "nodeId", nodeId, "error", Objects.toString(ex.getMessage(), ""));
        }
    }

    private boolean alreadyDeliveredNode(CampaignState state, String nodeId) {
        return nodeId.equals(state.getLastSentNodeId()) && StringUtils.hasText(state.getLastProviderMessageId());
    }

    private Map<String, Object> continueFlowAfterNode(CampaignVersion version, CampaignState state, Customer customer,
                                                    JsonNode node, String type, String nodeId) {
        boolean wait = "BUTTON".equals(type) || "LIST".equals(type) || "WAIT_FOR_REPLY".equals(type)
                || node.path("options").isArray() && !node.path("options").isEmpty();
        if (wait) {
            state.setState("WAITING_FOR_REPLY");
            state.setLastActivityAt(Instant.now());
            states.save(state);
            return Map.of("status", "WAITING_FOR_REPLY", "nodeId", nodeId, "customerId", customer.getId(),
                    "duplicateSkipped", true);
        }
        String next = text(node, "nextNode");
        if (!StringUtils.hasText(next)) {
            complete(state);
            return Map.of("status", "COMPLETED", "nodeId", nodeId, "customerId", customer.getId(), "duplicateSkipped", true);
        }
        state.setCurrentNodeId(next);
        state.setState("RUNNING");
        state.setLastActivityAt(Instant.now());
        states.save(state);
        JsonNode flow = readFlow(version);
        return executeNode(version, state, customer, findNode(flow, next));
    }

    private Message persistOutbound(UUID tenantId, CampaignState state, Customer customer, String body,
                                    String type, String wamid) {
        Conversation conv = conversations.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .orElseGet(() -> {
                    Conversation c = new Conversation();
                    c.setTenantId(tenantId);
                    c.setCustomerId(customer.getId());
                    c.setStatus("OPEN");
                    return conversations.save(c);
                });
        Message msg = new Message();
        msg.setTenantId(tenantId);
        msg.setConversationId(conv.getId());
        msg.setCustomerId(customer.getId());
        msg.setCampaignId(state.getCampaignId());
        msg.setDirection("OUT");
        msg.setType(type);
        msg.setBody(body);
        msg.setWaMessageId(wamid);
        msg.setDeliveryStatus("mock".equalsIgnoreCase(provider.id()) ? "MOCK_SIMULATED" : "SENT");
        msg.setSentAt(Instant.now());
        messages.save(msg);
        if ("template".equalsIgnoreCase(type)) {
            eligibility.onMarketingSent(customer);
        }
        touchConversation(conv, body, false);
        touchCampaign(tenantId, state.getCampaignId());
        return msg;
    }

    private void touchConversation(Conversation conv, String body, boolean inbound) {
        Instant now = Instant.now();
        conv.setLastMessageAt(now);
        String preview = body == null ? "" : body.substring(0, Math.min(200, body.length()));
        conv.setLastMessagePreview(preview);
        conv.setWindowExpiresAt(now.plus(24, ChronoUnit.HOURS));
        if (inbound) {
            conv.setLastCustomerMessageAt(now);
            conv.setUnreadCount(conv.getUnreadCount() + 1);
            conv.setStatus("OPEN");
        }
        conversations.save(conv);
    }

    private void touchCampaign(UUID tenantId, UUID campaignId) {
        if (campaignId == null) return;
        campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId).ifPresent(c -> {
            c.setModifiedDate(Instant.now());
            campaigns.save(c);
        });
    }

    private void clearCampaignErrors(UUID tenantId, UUID campaignId) {
        for (CampaignError err : campaignErrors.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId)) {
            err.setDeleted(true);
            campaignErrors.save(err);
        }
    }

    private boolean needsResendCurrentNode(CampaignState state, JsonNode node) {
        String nodeId = text(node, "id");
        String type = text(node, "type").toUpperCase(Locale.ROOT);
        boolean interactive = "BUTTON".equals(type) || "LIST".equals(type)
                || node.path("options").isArray() && !node.path("options").isEmpty();
        if (!interactive) return false;
        return !nodeId.equals(state.getLastSentNodeId());
    }

    private static boolean isInteractiveReply(String replyText) {
        if (!StringUtils.hasText(replyText)) return false;
        String t = replyText.trim().toLowerCase(Locale.ROOT);
        return Set.of("strength", "energy", "focus", "overall", "overall performance",
                "discover forge", "discover blood", "main menu", "coffee", "chocolate",
                "compare both", "explore coffee", "explore chocolate").contains(t)
                || t.startsWith("opt_");
    }

    private void tagCustomer(Customer customer, String interest, String product, UUID campaignId, UUID versionId) {
        String attrs = customer.getAttributesJson() == null ? "{}" : customer.getAttributesJson();
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = mapper.readValue(attrs, Map.class);
            if (StringUtils.hasText(interest)) map.put("interest", interest);
            if (StringUtils.hasText(product)) map.put("productInterest", product);
            if (campaignId != null) map.put("campaignId", campaignId.toString());
            if (versionId != null) map.put("campaignVersion", versionId.toString());
            map.put("selectedAt", Instant.now().toString());
            customer.setAttributesJson(mapper.writeValueAsString(map));
            customers.save(customer);
        } catch (Exception ignored) {
            // keep prior attributes
        }
    }

    private static String timelineEventForInterest(String interest, String product) {
        if (!StringUtils.hasText(interest)) return "CUSTOMER_REPLIED";
        return switch (interest.toUpperCase(Locale.ROOT)) {
            case "STRENGTH" -> "SELECTED_STRENGTH";
            case "ENERGY" -> "SELECTED_ENERGY";
            case "FOCUS" -> "SELECTED_FOCUS";
            case "OVERALL" -> "SELECTED_OVERALL";
            default -> "CUSTOMER_REPLIED";
        };
    }

    private void maybeCompleteCampaign(UUID tenantId, UUID campaignId) {
        List<CampaignState> all = states.findByTenantIdAndCampaignIdAndDeletedFalse(tenantId, campaignId);
        if (all.isEmpty()) return;
        boolean anyActive = all.stream().anyMatch(s ->
                List.of("QUEUED", "RUNNING", "WAITING_FOR_REPLY", "PAUSED").contains(s.getState()));
        if (!anyActive) {
            campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId).ifPresent(c -> {
                if (!"COMPLETED".equalsIgnoreCase(c.getStatus())) {
                    c.setStatus("COMPLETED");
                    campaigns.save(c);
                    recordEvent(tenantId, campaignId, null, "CAMPAIGN_COMPLETED", "{}");
                }
            });
        }
    }

    private Map<String, Object> handleMetaSessionBlocked(CampaignState state, Customer customer, String nodeId,
                                                         Exception ex) {
        UUID tenantId = state.getTenantId();
        String hint = "Meta blocked follow-up message — wait for template delivery from +91 95126 18333 first.";
        state.setState("WAITING_FOR_REPLY");
        state.setCurrentNodeId(nodeId);
        state.setFailureReason(hint);
        state.setLastActivityAt(Instant.now());
        states.save(state);

        CampaignError err = new CampaignError();
        err.setTenantId(tenantId);
        err.setCampaignId(state.getCampaignId());
        err.setErrorCode(metaSessionErrorCode(ex == null ? null : ex.getMessage()));
        err.setErrorMessage(hint);
        err.setRetryable(true);
        err.setRetryCount(0);
        recipients.findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(
                        tenantId, state.getCampaignId(), customer.getId())
                .ifPresent(r -> {
                    err.setCampaignRecipientId(r.getId());
                    if ("QUEUED".equalsIgnoreCase(r.getStatus())) {
                        r.setStatus("SENT");
                    }
                    r.setFailureReason(hint);
                    recipients.save(r);
                });
        campaignErrors.save(err);

        recordEvent(tenantId, state.getCampaignId(), customer.getId(), "SESSION_GATE_BLOCKED",
                "{\"nodeId\":\"" + nodeId + "\",\"metaCode\":\"" + escape(err.getErrorCode()) + "\"}");
        log.warn("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=META_SESSION_BLOCKED code={}",
                state.getCampaignId(), customer.getId(), nodeId, err.getErrorCode());
        return Map.of("status", "SESSION_GATE_BLOCKED", "nodeId", nodeId, "customerId", customer.getId(),
                "hint", hint, "metaErrorCode", err.getErrorCode());
    }

    private static boolean isMetaSessionBlockedError(String msg) {
        if (!StringUtils.hasText(msg)) return false;
        String m = msg.toLowerCase(Locale.ROOT);
        return msg.contains("131047") || msg.contains("131026")
                || m.contains("re-engagement") || m.contains("24 hour") || m.contains("24-hour");
    }

    private static String metaSessionErrorCode(String msg) {
        if (msg != null && msg.contains("131047")) return "META_131047";
        if (msg != null && msg.contains("131026")) return "META_131026";
        return "META_SESSION_BLOCKED";
    }

    private Customer upsertCustomerByMobile(UUID tenantId, String name, String mobile) {
        if (!StringUtils.hasText(mobile)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "mobile is required");
        }
        String digits = mobile.replaceAll("[^0-9]", "");
        if (digits.length() < 10) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid mobile: " + mobile);
        }
        String e164 = digits.startsWith("91") && digits.length() >= 12
                ? "+" + digits
                : "+91" + digits.substring(Math.max(0, digits.length() - 10));
        Customer customer = customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, e164)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, digits))
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, "+" + digits))
                .orElseGet(() -> {
                    Customer c = new Customer();
                    c.setTenantId(tenantId);
                    c.setMobileE164(e164);
                    c.setName(StringUtils.hasText(name) ? name : ("Customer " + digits.substring(digits.length() - 4)));
                    c.setOptedIn(true);
                    c.setBlacklisted(false);
                    c.setAttributesJson("{\"source\":\"campaign-recipient\"}");
                    return customers.save(c);
                });
        if (StringUtils.hasText(name) && !name.equals(customer.getName())) {
            customer.setName(name);
            customers.save(customer);
        }
        return customer;
    }

    private void assertNotMarketingThrottled(UUID tenantId, Customer customer) {
        Instant since = Instant.now().minus(24, ChronoUnit.HOURS);
        List<Message> inbound = messages.findByTenantIdAndCustomerIdAndDirectionAndDeletedFalseOrderByCreatedDateDesc(
                tenantId, customer.getId(), "IN", org.springframework.data.domain.PageRequest.of(0, 5)).getContent();
        boolean recentReply = inbound.stream().anyMatch(m -> {
            Instant t = m.getCreatedDate() != null ? m.getCreatedDate() : m.getSentAt();
            return t != null && t.isAfter(since);
        });
        if (recentReply) {
            log.info("CAMPAIGN_EXECUTION customer={} event=THROTTLE_BYPASS reason=RECENT_INBOUND", customer.getId());
            return;
        }
        boolean windowOpen = conversations.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .map(conv -> conv.getLastCustomerMessageAt() != null && conv.getLastCustomerMessageAt().isAfter(since))
                .orElse(false);
        if (windowOpen) {
            log.info("CAMPAIGN_EXECUTION customer={} event=THROTTLE_BYPASS reason=WINDOW_OPEN", customer.getId());
            return;
        }

        List<Message> recent = messages.findByTenantIdAndCustomerIdAndDirectionAndDeletedFalseOrderByCreatedDateDesc(
                tenantId, customer.getId(), "OUT", org.springframework.data.domain.PageRequest.of(0, 8)).getContent();
        for (Message m : recent) {
            if (!"FAILED".equalsIgnoreCase(m.getDeliveryStatus())) continue;
            if (m.getSentAt() != null && m.getSentAt().isBefore(Instant.now().minus(12, ChronoUnit.HOURS))) continue;
            String err = Objects.toString(m.getMetaErrorsJson(), "");
            if (err.contains("131049")) {
                throw new BusinessException(ErrorCode.BUSINESS_RULE,
                        "Meta blocked marketing to " + customer.getName() + " (" + customer.getMobileE164()
                                + ") with error 131049. Wait until they reply on WhatsApp, then Start again.");
            }
        }
    }

    private String waitForMetaDelivery(String wamid, int seconds) {
        if (!StringUtils.hasText(wamid)) return "UNKNOWN";
        Instant deadline = Instant.now().plusSeconds(Math.max(1, seconds));
        String last = "SENT";
        while (Instant.now().isBefore(deadline)) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
            Optional<Message> found = messages.findByWaMessageId(wamid);
            if (found.isPresent()) {
                Message m = found.get();
                try {
                    entityManager.refresh(m);
                } catch (Exception ignored) {
                    /* not managed in this persistence context */
                }
                last = Objects.toString(m.getDeliveryStatus(), "SENT").toUpperCase(Locale.ROOT);
                if ("DELIVERED".equals(last) || "READ".equals(last) || "FAILED".equals(last)) {
                    return last;
                }
            }
        }
        return last;
    }

    private String latestMetaError(String wamid) {
        return messages.findByWaMessageId(wamid)
                .map(m -> {
                    String json = m.getMetaErrorsJson();
                    if (StringUtils.hasText(json) && json.contains("131049")) {
                        return "Meta 131049 — marketing template not delivered (engagement throttle).";
                    }
                    return StringUtils.hasText(json) ? json : "Template delivery FAILED";
                })
                .orElse("Template delivery FAILED");
    }

    private void persistSendError(CampaignState state, Customer customer, String nodeId, Exception ex) {
        String msg = ex.getMessage() == null ? "send failed" : ex.getMessage();
        CampaignError err = new CampaignError();
        err.setTenantId(state.getTenantId());
        err.setCampaignId(state.getCampaignId());
        err.setErrorCode("FLOW_SEND_FAILED");
        err.setErrorMessage(msg.substring(0, Math.min(900, msg.length())));
        err.setRetryable(isTransientError(msg));
        err.setRetryCount(0);
        campaignErrors.save(err);
        recipients.findByTenantIdAndCampaignIdAndCustomerIdAndDeletedFalse(
                        state.getTenantId(), state.getCampaignId(), customer.getId())
                .ifPresent(r -> {
                    r.setStatus("FAILED");
                    r.setErrorCode("FLOW_SEND_FAILED");
                    r.setFailureReason(err.getErrorMessage());
                    r.setFailedAt(Instant.now());
                    r.setRetryCount(r.getRetryCount() + 1);
                    recipients.save(r);
                });
        log.warn("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=SEND_FAILED error={}",
                state.getCampaignId(), customer.getId(), nodeId, msg);
    }

    private static boolean isTransientError(String msg) {
        if (!StringUtils.hasText(msg)) return false;
        String m = msg.toLowerCase(Locale.ROOT);
        return m.contains("timeout") || m.contains("429") || m.contains("503") || m.contains("rate");
    }

    private void complete(CampaignState state) {
        state.setState("COMPLETED");
        state.setCompletedAt(Instant.now());
        state.setLastActivityAt(Instant.now());
        states.save(state);
        timeline.record(state.getTenantId(), state.getCustomerId(), "CAMPAIGN_COMPLETED", state.getCampaignId(),
                "Campaign flow completed");
        recordEvent(state.getTenantId(), state.getCampaignId(), state.getCustomerId(), "COMPLETED", "{}");
        log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=COMPLETED",
                state.getCampaignId(), state.getCustomerId(), state.getCurrentNodeId());
        maybeCompleteCampaign(state.getTenantId(), state.getCampaignId());
    }

    private void fail(CampaignState state, String reason) {
        state.setState("FAILED");
        state.setFailureReason(reason == null ? "error" : reason.substring(0, Math.min(900, reason.length())));
        state.setLastActivityAt(Instant.now());
        states.save(state);
        recordEvent(state.getTenantId(), state.getCampaignId(), state.getCustomerId(), "FAILED",
                "{\"reason\":\"" + escape(state.getFailureReason()) + "\"}");
        log.info("CAMPAIGN_EXECUTION campaign={} customer={} node={} event=FAILED reason={}",
                state.getCampaignId(), state.getCustomerId(), state.getCurrentNodeId(), state.getFailureReason());
        maybeCompleteCampaign(state.getTenantId(), state.getCampaignId());
    }

    private JsonNode matchOption(JsonNode options, String reply) {
        if (options == null || !options.isArray() || !StringUtils.hasText(reply)) return null;
        String r = reply.trim().toLowerCase(Locale.ROOT);
        for (JsonNode opt : options) {
            String title = text(opt, "title").toLowerCase(Locale.ROOT);
            String id = text(opt, "id").toLowerCase(Locale.ROOT);
            if (r.equals(title) || r.equals(id) || r.contains(title) || title.contains(r)) {
                return opt;
            }
        }
        return null;
    }

    private List<Map<String, String>> optionsAsList(JsonNode options) {
        List<Map<String, String>> list = new ArrayList<>();
        if (options == null || !options.isArray()) return list;
        for (JsonNode opt : options) {
            Map<String, String> row = new LinkedHashMap<>();
            row.put("id", firstNonBlank(text(opt, "id"), "opt" + list.size()));
            row.put("title", firstNonBlank(text(opt, "title"), "Option"));
            String desc = text(opt, "description");
            if (StringUtils.hasText(desc)) row.put("description", desc);
            list.add(row);
        }
        return list;
    }

    private List<Map<String, String>> optionsAsButtons(JsonNode options) {
        List<Map<String, String>> list = new ArrayList<>();
        if (options == null || !options.isArray()) return list;
        for (JsonNode opt : options) {
            if (list.size() >= 3) break;
            Map<String, String> b = new LinkedHashMap<>();
            b.put("id", firstNonBlank(text(opt, "id"), "opt" + list.size()));
            b.put("title", firstNonBlank(text(opt, "title"), "Option"));
            list.add(b);
        }
        return list;
    }

    private JsonNode readFlow(CampaignVersion version) {
        try {
            return mapper.readTree(version.getFlowJson());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Corrupt flow JSON");
        }
    }

    private static boolean requiresWhatsAppSession(String type) {
        return !"TEMPLATE".equalsIgnoreCase(type) && !"END".equalsIgnoreCase(type);
    }

    private boolean hasOpenWhatsAppSession(UUID tenantId, Customer customer, CampaignState state) {
        if (Boolean.TRUE.equals(REPLY_DRIVEN_SEND.get()) || Boolean.TRUE.equals(FLOW_START_SEND.get())) {
            return true;
        }
        if (state != null && state.getCampaignId() != null) {
            String st = state.getState() == null ? "" : state.getState().toUpperCase(Locale.ROOT);
            if (!Set.of("COMPLETED", "FAILED", "CANCELLED").contains(st)) {
                return true;
            }
        }
        return conversations.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .map(conv -> {
                    Instant now = Instant.now();
                    if (conv.getWindowExpiresAt() != null && conv.getWindowExpiresAt().isAfter(now)) {
                        return true;
                    }
                    if (conv.getLastMessageAt() != null
                            && conv.getLastMessageAt().isAfter(now.minus(5, ChronoUnit.MINUTES))) {
                        return true;
                    }
                    return conv.getLastCustomerMessageAt() != null
                            && conv.getLastCustomerMessageAt().isAfter(now.minus(24, ChronoUnit.HOURS));
                })
                .orElse(false);
    }

    private JsonNode findNode(JsonNode flow, String id) {
        if (!StringUtils.hasText(id)) return null;
        for (JsonNode n : flow.path("nodes")) {
            if (id.equals(text(n, "id"))) return n;
        }
        return null;
    }

    private Campaign requireCampaign(UUID id, UUID tenantId) {
        return campaigns.findByIdAndTenantIdAndDeletedFalse(id, tenantId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
    }

    private void recordEvent(UUID tenantId, UUID campaignId, UUID customerId, String type, String payload) {
        CampaignEvent e = new CampaignEvent();
        e.setTenantId(tenantId);
        e.setCampaignId(campaignId);
        e.setEventType(type);
        e.setEventTime(Instant.now());
        String base = StringUtils.hasText(payload) ? payload : "{}";
        if (customerId != null) {
            if (base.endsWith("}")) {
                e.setMetadataJson(base.substring(0, base.length() - 1)
                        + ",\"customerId\":\"" + customerId + "\"}");
            } else {
                e.setMetadataJson("{\"customerId\":\"" + customerId + "\",\"info\":\"" + escape(base) + "\"}");
            }
        } else {
            e.setMetadataJson(base);
        }
        events.save(e);
    }

    private static String extractId(Map<String, Object> meta) {
        if (meta == null) return null;
        Object messages = meta.get("messages");
        if (messages instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Map<?, ?> m) {
            Object id = m.get("id");
            return id == null ? null : id.toString();
        }
        return null;
    }

    private static String stripPlus(String mobile) {
        if (mobile == null) return "";
        return mobile.replace("+", "").replaceAll("[^0-9]", "");
    }

    private static String text(JsonNode n, String field) {
        if (n == null || n.isMissingNode()) return "";
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? "" : v.asText("");
    }

    private static String str(Object o) {
        return o == null ? "" : o.toString().trim();
    }

    private static String firstNonBlank(String... vals) {
        for (String v : vals) if (StringUtils.hasText(v)) return v;
        return "";
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
