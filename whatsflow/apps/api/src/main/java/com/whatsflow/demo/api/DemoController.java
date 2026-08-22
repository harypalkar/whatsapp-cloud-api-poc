package com.whatsflow.demo.api;

import com.whatsflow.common.api.ApiResponse;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.crm.repository.FollowUpTaskRepository;
import com.whatsflow.crm.repository.LeadRepository;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.demo.service.DemoAltitudeFlowService;
import com.whatsflow.demo.service.DemoCatalogService;
import com.whatsflow.demo.service.DemoOutboundControlService;
import com.whatsflow.demo.service.DemoPromoService;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.webhook.service.WebhookService;
import com.whatsflow.whatsapp.service.WhatsAppBusinessProfileService;
import com.whatsflow.whatsapp.service.WhatsAppSendReadinessService;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.whatsflow.exception.BusinessException;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.PageRequest;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/v1/demo")
@Tag(name = "Demo Mode")
public class DemoController {

    private final DemoCatalogService catalog;
    private final DemoAltitudeFlowService altitudeFlow;
    private final DemoProperties props;
    private final DemoPromoService promoService;
    private final WhatsAppProperties whatsApp;
    private final WebhookService webhooks;
    private final CustomerRepository customers;
    private final CustomerTimelineService timeline;
    private final LeadRepository leads;
    private final FollowUpTaskRepository tasks;
    private final Environment env;
    private final WhatsAppBusinessProfileService profile;
    private final WhatsAppSendReadinessService sendReadiness;
    private final DemoOutboundControlService outboundControl;
    private final MessageRepository messages;

    public DemoController(DemoCatalogService catalog, DemoAltitudeFlowService altitudeFlow,
                          DemoProperties props, DemoPromoService promoService,
                          WhatsAppProperties whatsApp, WebhookService webhooks, CustomerRepository customers,
                          CustomerTimelineService timeline, LeadRepository leads, FollowUpTaskRepository tasks,
                          Environment env, WhatsAppBusinessProfileService profile,
                          WhatsAppSendReadinessService sendReadiness,
                          DemoOutboundControlService outboundControl, MessageRepository messages) {
        this.catalog = catalog;
        this.altitudeFlow = altitudeFlow;
        this.props = props;
        this.promoService = promoService;
        this.whatsApp = whatsApp;
        this.webhooks = webhooks;
        this.customers = customers;
        this.timeline = timeline;
        this.leads = leads;
        this.tasks = tasks;
        this.env = env;
        this.profile = profile;
        this.sendReadiness = sendReadiness;
        this.outboundControl = outboundControl;
        this.messages = messages;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", props.isEnabled());
        m.put("email", props.getEmail());
        m.put("companyName", props.getCompanyName());
        m.put("provider", whatsApp.getProvider());
        m.put("mode", "meta".equalsIgnoreCase(whatsApp.getProvider()) ? "REAL" : "DEMO_SIMULATED");
        m.put("primaryCustomer", props.getPrimaryCustomerPhone());
        m.put("promoCode", props.getPromoCode());
        m.put("campaignName", props.getCampaignName());
        m.put("whatsappReadiness", sendReadiness.readiness());
        m.put("hint", "Login with demo user when Demo Mode is enabled on the API.");
        return ApiResponse.ok(m);
    }

    @GetMapping("/whatsapp/readiness")
    public ApiResponse<Map<String, Object>> whatsappReadiness() {
        return ApiResponse.ok(sendReadiness.readiness());
    }

    /** Why phone may show nothing — last sends, target number, Meta checklist. */
    @GetMapping("/whatsapp/delivery-check")
    public ApiResponse<Map<String, Object>> deliveryCheck(@RequestParam(required = false) String mobile) {
        requireDemo();
        UUID tenantId = TenantContext.requireTenantId();
        String digits = StringUtils.hasText(mobile) ? mobile.replaceAll("\\D", "") : props.resolveCustomer1();
        if (digits.length() == 10) {
            digits = "91" + digits;
        }
        final String target = digits;
        Customer customer = customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, "+" + target)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, target))
                .orElse(null);

        Map<String, Object> out = new LinkedHashMap<>(sendReadiness.readiness());
        out.put("senderDisplay", "Altitude Labs");
        out.put("senderPhone", "+91 95126 18333");
        out.put("senderPhoneNumberId", whatsApp.getPhoneNumberId());
        out.put("targetMobile", "+" + target);
        out.put("targetMobileDigits", target);
        out.put("customerFound", customer != null);
        out.put("customerName", customer != null ? customer.getName() : props.getPrimaryCustomerName());
        out.put("webhookUrl", "https://overreach-wired-copper.ngrok-free.dev/webhook/whatsapp");
        out.put("verifyToken", whatsApp.getVerifyToken());

        List<Map<String, Object>> recent = new ArrayList<>();
        if (customer != null) {
            try {
                for (Message m : messages.findByTenantIdAndCustomerIdAndDirectionAndDeletedFalseOrderByCreatedDateDesc(
                        tenantId, customer.getId(), "OUT", PageRequest.of(0, 5))) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("type", m.getType());
                    row.put("status", m.getDeliveryStatus());
                    row.put("body", m.getBody());
                    row.put("waMessageId", m.getWaMessageId());
                    row.put("sentAt", m.getSentAt());
                    row.put("metaErrors", m.getMetaErrorsJson());
                    recent.add(row);
                }
            } catch (Exception ex) {
                out.put("lastOutboundError", ex.getMessage());
            }
        }
        out.put("lastOutbound", recent);
        out.put("checklist", List.of(
                "Meta Developer Console -> WhatsApp -> API Setup -> add test number exactly as +" + target,
                "On phone: open WhatsApp -> Updates tab (business templates often land here)",
                "Search chat: Altitude Labs (team number +91 95126 18333 is the channel only)",
                "Confirm this SIM is +" + target + " — if your number is different, add it in Meta and as campaign recipient",
                "Restart backend after changing WHATSAPP_TOKEN in .env",
                "Keep ngrok running for button taps after Welcome"));
        return ApiResponse.ok(out);
    }

    @GetMapping("/catalog")
    public ApiResponse<Map<String, Object>> catalog() {
        return ApiResponse.ok(catalog.fullCatalog());
    }

    @GetMapping("/catalog/{module}")
    public ApiResponse<Object> module(@PathVariable String module) {
        Map<String, Object> all = catalog.fullCatalog();
        Object value = all.getOrDefault(module, Map.of("error", "Unknown module"));
        return ApiResponse.ok(value);
    }

    @PostMapping("/scenarios/{id}/run")
    public ApiResponse<Map<String, Object>> runScenario(@PathVariable String id) {
        return ApiResponse.ok(Map.of(
                "scenarioId", id,
                "status", "EXECUTED",
                "steps", List.of(
                        "Loaded demo audience segment",
                        "Selected approved WhatsApp template",
                        "Queued provider sends",
                        "Updated campaign statistics",
                        "Created inbox follow-up threads"
                ),
                "message", "Demo scenario executed successfully."
        ));
    }

    @PostMapping("/altitude-flow/run")
    public ApiResponse<Map<String, Object>> runAltitudeMockFlow() {
        requireDemo();
        return ApiResponse.ok(altitudeFlow.runMockDemo(), "Altitude mock flow completed for 3 customers");
    }

    /** Pause all RUNNING campaigns and QUEUED flow states — stops background WhatsApp spam. */
    @PostMapping("/campaigns/stop-outbound")
    public ApiResponse<Map<String, Object>> stopOutbound() {
        requireDemo();
        return ApiResponse.ok(outboundControl.stopAllOutbound(TenantContext.requireTenantId()));
    }

    @PostMapping("/whatsapp/send-promo")
    public ApiResponse<Map<String, Object>> sendPromo(@RequestBody(required = false) Map<String, String> body) {
        requireDemo();
        String mobile = body != null ? body.get("mobile") : null;
        boolean confirmReal = body != null && Boolean.parseBoolean(body.getOrDefault("confirmReal", "false"));
        return ApiResponse.ok(promoService.sendPromo(mobile, confirmReal));
    }

    /** Direct send template to Harish (917506426501). Requires Meta + confirmReal=true. */
    @PostMapping("/whatsapp/send-harish")
    public ApiResponse<Map<String, Object>> sendHarish(@RequestBody(required = false) Map<String, String> body) {
        requireDemo();
        boolean confirmReal = body == null || Boolean.parseBoolean(body.getOrDefault("confirmReal", "true"));
        sendReadiness.assertCanDeliverToPhone(confirmReal);
        Map<String, Object> result = promoService.sendPromo(props.resolveCustomer1(), true);
        result.put("target", "Harish");
        result.put("mobile", props.resolveCustomer1());
        return ApiResponse.ok(result, "Template sent to Harish via Meta");
    }

    /** Same Altitude campaign send as Harish/Amit, to Bharat. Skips if still Meta-blocked (131049). */
    @PostMapping("/whatsapp/send-bharat")
    public ApiResponse<Map<String, Object>> sendBharat(@RequestBody(required = false) Map<String, String> body) {
        requireDemo();
        boolean confirmReal = body == null || Boolean.parseBoolean(body.getOrDefault("confirmReal", "true"));
        sendReadiness.assertCanDeliverToPhone(confirmReal);
        String mobile = StringUtils.hasText(props.resolveCustomer3()) ? props.resolveCustomer3() : "917718884343";
        Map<String, Object> result = promoService.sendCampaignToMobile(mobile, "Bharat", true);
        result.put("target", "Bharat");
        result.put("mobile", mobile);
        String status = Objects.toString(result.get("status"), "");
        return ApiResponse.ok(result, "SKIPPED".equalsIgnoreCase(status)
                ? "Bharat skipped — still restricted by Meta 131049"
                : "Altitude Labs campaign sent to Bharat via Meta");
    }

    @PostMapping("/whatsapp/simulate-reply")
    public ApiResponse<Map<String, Object>> simulateReply(@RequestBody Map<String, String> body) {
        requireDemo();
        UUID tenantId = TenantContext.requireTenantId();
        String mobile = body.getOrDefault("mobile", props.getPrimaryCustomerPhone());
        String buttonId = body.get("buttonId");
        String buttonTitle = body.get("buttonTitle");
        if (StringUtils.hasText(buttonId) || StringUtils.hasText(buttonTitle)) {
            webhooks.simulateInboundButtonReply(tenantId, mobile,
                    StringUtils.hasText(buttonId) ? buttonId : "opt",
                    StringUtils.hasText(buttonTitle) ? buttonTitle : body.getOrDefault("text", "Strength"));
            return ApiResponse.ok(Map.of(
                    "status", "SIMULATED",
                    "mobile", mobile,
                    "buttonId", buttonId,
                    "buttonTitle", buttonTitle,
                    "message", "Interactive button tap processed into campaign flow"
            ));
        }
        String text = body.getOrDefault("text", "Interested");
        webhooks.simulateInboundReply(tenantId, mobile, text);
        return ApiResponse.ok(Map.of(
                "status", "SIMULATED",
                "mobile", mobile,
                "text", text,
                "message", "Inbound reply processed into CRM/conversation/lead pipeline"
        ));
    }

    @GetMapping("/control-center")
    public ApiResponse<Map<String, Object>> controlCenter() {
        requireDemo();
        UUID tenantId = TenantContext.requireTenantId();
        String phone = props.getPrimaryCustomerPhone();
        var customer = customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, phone)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, "+" + phone));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("company", props.getCompanyName());
        m.put("brandName", "Altitude Labs");
        m.put("provider", whatsApp.getProvider());
        m.put("mode", "meta".equalsIgnoreCase(whatsApp.getProvider()) ? "REAL" : "DEMO_SIMULATED");
        m.put("senderProfile", profile.senderProfileCard());
        m.put("primaryCustomer", phone);
        m.put("promoCode", props.getPromoCode());
        m.put("campaignName", props.getCampaignName());
        m.put("customerId", customer.map(c -> c.getId()).orElse(null));
        m.put("leads", leads.findByTenantIdAndDeletedFalseOrderByModifiedDateDesc(tenantId).size());
        m.put("tasks", tasks.findByTenantIdAndDeletedFalseOrderByDueDateAsc(tenantId).size());
        customer.ifPresent(c -> m.put("timeline", timeline.list(tenantId, c.getId())));
        return ApiResponse.ok(m);
    }

    @PostMapping("/reset")
    public ApiResponse<Map<String, Object>> reset() {
        requireDemo();
        if (Arrays.stream(env.getActiveProfiles()).noneMatch(p -> p.equals("demo") || p.equals("local"))) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Demo reset is only available on local/demo profiles");
        }
        return ApiResponse.ok(Map.of(
                "status", "ACKNOWLEDGED",
                "message", "Delete ./data/whatsflow-local or ./data/whatsflow-demo and restart API to reseed Altitude Labs."
        ));
    }

    private void requireDemo() {
        if (!props.isEnabled()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Demo Mode is disabled");
        }
    }
}
