package com.whatsflow.demo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsflow.campaign.dto.CampaignForm;
import com.whatsflow.campaign.service.CampaignFlowEngine;
import com.whatsflow.campaign.service.CampaignFormImportService;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.whatsapp.spi.WhatsAppProvider;
import com.whatsflow.tenant.TenantContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One-click Altitude Higher Level mock demo: import → publish → start → simulate 3 customer paths.
 */
@Service
public class DemoAltitudeFlowService {

    private final CampaignFormImportService formImport;
    private final CampaignFlowEngine flowEngine;
    private final CustomerRepository customers;
    private final DemoProperties props;
    private final ObjectMapper mapper;
    private final WhatsAppProvider provider;

    public DemoAltitudeFlowService(CampaignFormImportService formImport,
                                   CampaignFlowEngine flowEngine,
                                   CustomerRepository customers,
                                   DemoProperties props,
                                   ObjectMapper mapper,
                                   WhatsAppProvider provider) {
        this.formImport = formImport;
        this.flowEngine = flowEngine;
        this.customers = customers;
        this.props = props;
        this.mapper = mapper;
        this.provider = provider;
    }

    @Transactional
    public Map<String, Object> runMockDemo() {
        if ("meta".equalsIgnoreCase(provider.id())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "One-click mock demo is disabled in REAL Meta mode. Use Demo Control send buttons instead.");
        }
        UUID tenantId = TenantContext.requireTenantId();
        Map<String, Object> flow = loadMockFlow();

        CampaignForm form = new CampaignForm(
                "2.0",
                new CampaignForm.CampaignSpec(
                        "Altitude Higher Level (Mock Demo)",
                        "One-click mock: Strength / Energy / Focus for 3 customers",
                        "LEAD_GENERATION",
                        "WHATSAPP",
                        "altitude_welcome_promo",
                        "en",
                        props.getPromoCode(),
                        "IMMEDIATE",
                        false,
                        List.of(),
                        Map.of("source", "demo-one-click")
                ),
                List.of(
                        recipient("Harish", props.resolveCustomer1()),
                        recipient("Amit", requireMobile(props.resolveCustomer2(), "917718986249")),
                        recipient("Bharat", requireMobile(props.resolveCustomer3(), "917718884343"))
                ),
                new CampaignForm.LaunchSpec(false, true, true, "demo-altitude-" + System.currentTimeMillis(), false, false),
                flow
        );

        Map<String, Object> imported = formImport.importForm(form, false);
        UUID campaignId = UUID.fromString(imported.get("campaignId").toString());

        flowEngine.publish(campaignId);

        Customer harish = requireCustomer(tenantId, props.resolveCustomer1());
        Customer amit = requireCustomer(tenantId, requireMobile(props.resolveCustomer2(), "917718986249"));
        Customer bharat = requireCustomer(tenantId, requireMobile(props.resolveCustomer3(), "917718884343"));

        Map<String, Object> start = flowEngine.start(
                campaignId,
                List.of(harish.getId(), amit.getId(), bharat.getId()),
                "demo-altitude-start-" + System.currentTimeMillis(),
                false);
        flowEngine.processQueuedFlowStates(50);

        List<Map<String, Object>> simulations = new ArrayList<>();
        simulations.add(sim(campaignId, harish.getId(), "Strength", "Discover Forge"));
        simulations.add(sim(campaignId, amit.getId(), "Energy", "Discover Blood"));
        simulations.add(sim(campaignId, bharat.getId(), "Focus", "Coffee"));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("campaignId", campaignId);
        out.put("campaignName", imported.get("campaignName"));
        out.put("start", start);
        out.put("simulations", simulations);
        out.put("analytics", flowEngine.flowAnalytics(campaignId));
        out.put("states", flowEngine.listStates(tenantId, campaignId));
        out.put("message", "Mock demo complete — Harish=Strength, Amit=Energy, Bharat=Focus");
        return out;
    }

    private Map<String, Object> sim(UUID campaignId, UUID customerId, String... replies) {
        Map<String, Object> last = Map.of();
        for (String reply : replies) {
            last = flowEngine.simulateReply(campaignId, customerId, reply);
        }
        return last;
    }

    private Customer requireCustomer(UUID tenantId, String mobile) {
        String digits = mobile.replaceAll("[^0-9]", "");
        String e164 = digits.startsWith("91") ? "+" + digits : "+91" + digits.substring(Math.max(0, digits.length() - 10));
        return customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, e164)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, digits))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Customer not found: " + mobile));
    }

    private static CampaignForm.RecipientSpec recipient(String name, String mobile) {
        return new CampaignForm.RecipientSpec(name, mobile, null, Map.of("role", "FLOW_DEMO"));
    }

    private static String requireMobile(String configured, String fallback) {
        return configured == null || configured.isBlank() ? fallback : configured;
    }

    private Map<String, Object> loadMockFlow() {
        try {
            byte[] bytes = new ClassPathResource("demo/altitude-higher-level-mock.flow.json")
                    .getInputStream().readAllBytes();
            String json = new String(bytes, StandardCharsets.UTF_8);
            Map<String, Object> raw = mapper.readValue(json, new TypeReference<>() {});
            Map<String, Object> flow = new LinkedHashMap<>();
            flow.put("entryNode", raw.get("entryNode"));
            flow.put("nodes", raw.get("nodes"));
            return flow;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "Failed to load demo flow JSON");
        }
    }
}
