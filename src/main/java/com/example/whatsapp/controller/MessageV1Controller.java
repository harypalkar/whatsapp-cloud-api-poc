package com.example.whatsapp.controller;

import com.example.whatsapp.dto.BulkSendTemplateRequest;
import com.example.whatsapp.dto.SendMessageV1Request;
import com.example.whatsapp.dto.SendResult;
import com.example.whatsapp.dto.SendTemplateRequest;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.exception.BusinessException;
import com.example.whatsapp.repository.CustomerRepository;
import com.example.whatsapp.service.CompliantTemplateSendService;
import com.example.whatsapp.service.ConversationService;
import com.example.whatsapp.service.WhatsAppCredentialResolver;
import com.example.whatsapp.service.WhatsAppService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/messages")
@RequiredArgsConstructor
@Tag(name = "Messages V1", description = "Multi-tenant WhatsApp outbound messaging")
public class MessageV1Controller {

    private final WhatsAppService whatsAppService;
    private final WhatsAppCredentialResolver credentialResolver;
    private final CompliantTemplateSendService compliantTemplateSendService;
    private final ConversationService conversationService;
    private final CustomerRepository customerRepository;

    @PostMapping("/send-template")
    @Operation(
            summary = "Send marketing template",
            description = "Cold outreach to ANY opted-in mobile — no customer Hi required. "
                    + "OPTED_OUT and TEMPORARILY_BLOCKED (131049) are skipped. Meta is the delivery authority.")
    public ResponseEntity<Map<String, Object>> sendTemplate(@Valid @RequestBody SendTemplateRequest request) {
        return ResponseEntity.ok(toMap(compliantTemplateSendService.sendPromo(request)));
    }

    @PostMapping("/send-template/bulk")
    @Operation(summary = "Bulk approved-template send with eligibility checks and no 131049 retry")
    public ResponseEntity<Map<String, Object>> sendTemplateBulk(@Valid @RequestBody BulkSendTemplateRequest request) {
        List<Map<String, Object>> results = new ArrayList<>();
        int sent = 0;
        int failed = 0;
        int skipped = 0;
        for (SendTemplateRequest recipient : request.resolvedRecipients()) {
            SendResult result = compliantTemplateSendService.sendPromo(recipient);
            results.add(toMap(result));
            if ("SENT".equals(result.getStatus())) {
                sent++;
            } else if (result.getSkipReason() != null) {
                skipped++;
            } else {
                failed++;
            }
        }
        Map<String, Object> body = new HashMap<>();
        body.put("sent", sent);
        body.put("failed", failed);
        body.put("skipped", skipped);
        body.put("total", sent + failed + skipped);
        body.put("results", results);
        return ResponseEntity.ok(body);
    }

    @PostMapping("/send")
    @Operation(summary = "Send WhatsApp message (text / template / media / location / buttons)")
    public ResponseEntity<Map<String, Object>> send(@Valid @RequestBody SendMessageV1Request request) {
        var creds = credentialResolver.resolve();
        String type = request.getType() != null ? request.getType() : "text";
        if (isSessionType(type)) {
            Customer customer = customerRepository.findByMobile(request.getCustomerNumber()).orElse(null);
            if (customer != null && !conversationService.inCustomerServiceWindow(customer.getLastInboundAt())) {
                throw new BusinessException(
                        "Use an approved template to contact this customer.",
                        HttpStatus.BAD_REQUEST);
            }
        }
        Map<String, Object> metaResponse = whatsAppService.sendV1(request);

        Map<String, Object> body = new HashMap<>();
        body.put("status", "SENT");
        body.put("companyId", creds.getCompanyId());
        body.put("sender", creds.getDisplayPhoneNumber());
        body.put("receiver", request.getCustomerNumber());
        body.put("customerName", request.getCustomerName());
        body.put("promoCode", request.getPromoCode());
        body.put("type", type);
        body.put("meta", metaResponse);
        body.put("displayNameNote",
                "WhatsApp sender display name is controlled by Meta Business Manager, not this API payload.");
        return ResponseEntity.ok(body);
    }

    private Map<String, Object> toMap(SendResult result) {
        var creds = credentialResolver.resolve();
        Map<String, Object> body = new HashMap<>();
        body.put("customerId", result.getCustomerId());
        body.put("mobile", result.getMobile());
        body.put("receiver", result.getMobile());
        body.put("campaignId", result.getCampaignId());
        body.put("templateName", result.getTemplateName() != null ? result.getTemplateName() : creds.getTemplateName());
        body.put("category", result.getCategory());
        body.put("status", result.getStatus());
        body.put("wamid", result.getWamid());
        body.put("metaErrorCode", result.getMetaErrorCode());
        body.put("metaErrorMessage", result.getMetaErrorMessage());
        body.put("retryable", result.isRetryable());
        body.put("customerEligibility", result.getCustomerEligibility());
        body.put("skipReason", result.getSkipReason());
        body.put("companyId", creds.getCompanyId());
        return body;
    }

    private static boolean isSessionType(String type) {
        String t = type.toLowerCase();
        return "text".equals(t) || "buttons".equals(t) || "interactive".equals(t)
                || "media".equals(t) || "image".equals(t) || "document".equals(t)
                || "video".equals(t) || "audio".equals(t) || "location".equals(t) || "cta".equals(t);
    }
}
