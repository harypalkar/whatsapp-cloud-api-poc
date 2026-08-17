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
import com.whatsflow.customer.repository.CustomerRepository;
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
                              WebhookProviderEventRepository providerEvents, ObjectMapper mapper) {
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

        List<String> activeStates = List.of("RUNNING", "WAITING_FOR_REPLY", "QUEUED");
        List<Map<String, Object>> started = new ArrayList<>();
        for (UUID customerId : customerIds) {
            Customer customer = customers.findById(customerId)
                    .filter(c -> tenantId.equals(c.getTenantId()) && !c.isDeleted())
                    .orElseThrow(() -> new NotFoundException("Customer not found: " + customerId));

            Optional<CampaignState> alreadyActive = states.findFirstByTenantIdAndCampaignIdAndCustomerIdAndStateInAndDeletedFalse(
                    tenantId, campaignId, customerId, activeStates);
            if (alreadyActive.isPresent()) {
                log.warn("CAMPAIGN_EXECUTION campaign={} customer={} event=START_SKIPPED reason=already_active state={}",
                        campaignId, customerId, alreadyActive.get().getState());
                started.add(Map.of(
                        "status", "SKIPPED",
                        "reason", "already_active",
                        "customerId", customerId,
                        "stateId", alreadyActive.get().getId(),
                        "flowState", alreadyActive.get().getState()));
                continue;
            }

            cancelStaleQueuedStates(tenantId, campaignId, customerId);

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

            started.add(Map.of("status", "QUEUED", "customerId", customerId, "stateId", state.getId()));
        }

        return buildStartResponse(campaignId, version.getId(), exec, started);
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

    public List<CampaignError> listFlowErrors(UUID campaignId) {
        return campaignErrors.findByTenantIdAndCampaignIdAndDeletedFalse(
                TenantContext.requireTenantId(), campaignId);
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
        return processed;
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

        Optional<CampaignState> waiting = states
                .findFirstByTenantIdAndCustomerIdAndStateInAndDeletedFalseOrderByLastActivityAtDesc(
                        tenantId, customer.getId(), List.of("WAITING_FOR_REPLY", "RUNNING"));
        if (waiting.isEmpty()) {
            return false;
        }
        CampaignState state = waiting.get();
        if (!"WAITING_FOR_REPLY".equals(state.getState())) {
            return false;
        }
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
        return out;
    }

    private boolean isCampaignPaused(UUID tenantId, UUID campaignId) {
        return campaigns.findByIdAndTenantIdAndDeletedFalse(campaignId, tenantId)
                .map(c -> "PAUSED".equalsIgnoreCase(c.getStatus()))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getLatestFlow(UUID tenantId, UUID campaignId) {
        requireCampaign(campaignId, tenantId);
        List<CampaignVersion> list = versions.findByTenantIdAndCampaignIdAndDeletedFalseOrderByVersionNoDesc(tenantId, campaignId);
        Map<String, Object> out = new LinkedHashMap<>();
        if (list.isEmpty()) {
            out.put("flow", null);
            out.put("version", null);
            return out;
        }
        CampaignVersion v = list.get(0);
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
                    && !hasOpenWhatsAppSession(tenantId, customer)) {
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
                        "hint", "Customer must reply on WhatsApp before this message can be delivered.");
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

            recipients.findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, customer.getId())
                    .ifPresent(r -> {
                        if (state.getCampaignId().equals(r.getCampaignId())) {
                            r.setStatus("SENT");
                            r.setWaMessageId(wamid);
                            r.setMessageId(msg.getId());
                            r.setSentAt(Instant.now());
                            recipients.save(r);
                        }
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
            state.setCurrentNodeId(next);
            state.setState("RUNNING");
            states.save(state);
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
        conv.setLastMessagePreview(body == null ? "" : body.substring(0, Math.min(200, body.length())));
        conversations.save(conv);
        return msg;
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
        String hint = "Template delivered. Buttons blocked by Meta until customer replies once.";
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
        recipients.findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(tenantId, customer.getId())
                .ifPresent(r -> {
                    if (state.getCampaignId().equals(r.getCampaignId())) {
                        err.setCampaignRecipientId(r.getId());
                        if ("QUEUED".equalsIgnoreCase(r.getStatus())) {
                            r.setStatus("SENT");
                        }
                        r.setFailureReason(hint);
                        recipients.save(r);
                    }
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
        if (!customer.isOptedIn()) {
            customer.setOptedIn(true);
            customers.save(customer);
        }
        return customer;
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
        recipients.findFirstByTenantIdAndCustomerIdAndDeletedFalseOrderByCreatedDateDesc(
                        state.getTenantId(), customer.getId())
                .ifPresent(r -> {
                    if (state.getCampaignId().equals(r.getCampaignId())) {
                        r.setStatus("FAILED");
                        r.setErrorCode("FLOW_SEND_FAILED");
                        r.setFailureReason(err.getErrorMessage());
                        r.setFailedAt(Instant.now());
                        r.setRetryCount(r.getRetryCount() + 1);
                        recipients.save(r);
                    }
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

    private boolean hasOpenWhatsAppSession(UUID tenantId, Customer customer) {
        if (Boolean.TRUE.equals(REPLY_DRIVEN_SEND.get()) || Boolean.TRUE.equals(FLOW_START_SEND.get())) {
            return true;
        }
        return conversations.findByTenantIdAndCustomerIdAndDeletedFalse(tenantId, customer.getId())
                .map(conv -> {
                    Instant now = Instant.now();
                    if (conv.getWindowExpiresAt() != null && conv.getWindowExpiresAt().isAfter(now)) {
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
