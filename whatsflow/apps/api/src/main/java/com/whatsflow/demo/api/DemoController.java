package com.whatsflow.demo.api;

import com.whatsflow.common.api.ApiResponse;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.crm.repository.FollowUpTaskRepository;
import com.whatsflow.crm.repository.LeadRepository;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.demo.service.DemoCatalogService;
import com.whatsflow.demo.service.DemoPromoService;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.webhook.service.WebhookService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/v1/demo")
@Tag(name = "Demo Mode")
public class DemoController {

    private final DemoCatalogService catalog;
    private final DemoProperties props;
    private final DemoPromoService promoService;
    private final WhatsAppProperties whatsApp;
    private final WebhookService webhooks;
    private final CustomerRepository customers;
    private final CustomerTimelineService timeline;
    private final LeadRepository leads;
    private final FollowUpTaskRepository tasks;
    private final Environment env;

    public DemoController(DemoCatalogService catalog, DemoProperties props, DemoPromoService promoService,
                          WhatsAppProperties whatsApp, WebhookService webhooks, CustomerRepository customers,
                          CustomerTimelineService timeline, LeadRepository leads, FollowUpTaskRepository tasks,
                          Environment env) {
        this.catalog = catalog;
        this.props = props;
        this.promoService = promoService;
        this.whatsApp = whatsApp;
        this.webhooks = webhooks;
        this.customers = customers;
        this.timeline = timeline;
        this.leads = leads;
        this.tasks = tasks;
        this.env = env;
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
        m.put("hint", "Login with demo user when Demo Mode is enabled on the API.");
        return ApiResponse.ok(m);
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

    @PostMapping("/whatsapp/send-promo")
    public ApiResponse<Map<String, Object>> sendPromo(@RequestBody(required = false) Map<String, String> body) {
        requireDemo();
        String mobile = body != null ? body.get("mobile") : null;
        return ApiResponse.ok(promoService.sendPromo(mobile));
    }

    @PostMapping("/whatsapp/simulate-reply")
    public ApiResponse<Map<String, Object>> simulateReply(@RequestBody Map<String, String> body) {
        requireDemo();
        UUID tenantId = TenantContext.requireTenantId();
        String mobile = body.getOrDefault("mobile", props.getPrimaryCustomerPhone());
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
        m.put("provider", whatsApp.getProvider());
        m.put("mode", "meta".equalsIgnoreCase(whatsApp.getProvider()) ? "REAL" : "DEMO_SIMULATED");
        m.put("businessNumber", "+91 95126 18333");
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
