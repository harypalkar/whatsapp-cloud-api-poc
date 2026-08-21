package com.whatsflow.webhook.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.whatsflow.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Processes one inbound Meta message in its own transaction so flow advances even if
 * the outer webhook envelope transaction rolls back.
 */
@Service
public class WebhookInboundProcessor {

    private final WebhookService webhookService;

    public WebhookInboundProcessor(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void process(UUID tenantId, JsonNode message) {
        UUID priorTenant = TenantContext.getTenantId().orElse(null);
        try {
            TenantContext.setTenantId(tenantId);
            webhookService.processInboundMessage(tenantId, message);
        } finally {
            if (priorTenant != null) {
                TenantContext.setTenantId(priorTenant);
            } else {
                TenantContext.clear();
            }
        }
    }
}
