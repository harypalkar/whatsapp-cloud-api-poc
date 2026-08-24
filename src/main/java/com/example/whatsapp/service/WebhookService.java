package com.example.whatsapp.service;

import com.example.whatsapp.dto.IncomingMessageDto;
import com.example.whatsapp.dto.WhatsAppWebhookMessage;
import com.example.whatsapp.dto.WhatsAppWebhookPayload;
import com.example.whatsapp.dto.WhatsAppWebhookStatus;
import com.example.whatsapp.entity.CampaignRecipient;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.entity.MessageEvent;
import com.example.whatsapp.entity.MessageRecord;
import com.example.whatsapp.repository.CampaignRecipientRepository;
import com.example.whatsapp.repository.CustomerRepository;
import com.example.whatsapp.repository.MessageEventRepository;
import com.example.whatsapp.repository.MessageRecordRepository;
import com.example.whatsapp.tenant.Tenants;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookService {

    private static final String WHATSAPP_OBJECT = "whatsapp_business_account";

    private final ConversationService conversationService;
    private final ObjectMapper objectMapper;
    private final WhatsAppService whatsAppService;
    private final CustomerRepository customerRepository;
    private final MarketingEligibilityService eligibilityService;
    private final MetaDeliveryExceptionHandler metaErrors;
    private final MessageEventRepository messageEventRepository;
    private final MessageRecordRepository messageRecordRepository;
    private final CampaignRecipientRepository campaignRecipientRepository;

    public void processWebhook(WhatsAppWebhookPayload payload) {
        log.info("Webhook event received: object={}", payload.getObject());
        logPayload(payload);

        if (payload.getObject() != null && !WHATSAPP_OBJECT.equals(payload.getObject())) {
            log.warn("Webhook event ignored: unexpected object={}", payload.getObject());
            return;
        }

        if (payload.getEntry() == null) {
            log.warn("Webhook event ignored: no entries in payload");
            return;
        }

        for (var entry : payload.getEntry()) {
            if (entry.getChanges() == null) {
                continue;
            }

            for (var change : entry.getChanges()) {
                log.info("Webhook event: field={}", change.getField());
                if (change.getValue() == null) {
                    continue;
                }

                if (change.getValue().getStatuses() != null) {
                    for (WhatsAppWebhookStatus status : change.getValue().getStatuses()) {
                        handleStatus(status);
                    }
                }

                if (change.getValue().getMessages() != null) {
                    for (WhatsAppWebhookMessage message : change.getValue().getMessages()) {
                        extractMessage(message).ifPresent(this::handleIncomingMessage);
                    }
                }
            }
        }
    }

    private void handleStatus(WhatsAppWebhookStatus status) {
        if (status == null || status.getId() == null || status.getStatus() == null) {
            return;
        }
        String errorCode = firstErrorCode(status.getErrors());
        String errorMessage = status.getErrors() == null ? null : String.valueOf(status.getErrors());
        log.info(
                "Delivery/read status: waMessageId={}, status={}, recipient={}, errorCode={}, errors={}",
                status.getId(),
                status.getStatus(),
                status.getRecipient_id(),
                errorCode,
                status.getErrors());
        conversationService.updateDeliveryStatus(status.getId(), status.getStatus());
        if (errorCode != null) {
            messageRecordRepository.findByWaMessageId(status.getId()).ifPresent(record -> {
                record.setErrorCode(errorCode);
                record.setErrorMessage(errorMessage);
                messageRecordRepository.save(record);
            });
        }

        String normalized = status.getStatus().toUpperCase();
        Customer customer = findCustomer(status.getRecipient_id());
        if (customer != null) {
            eligibilityService.onWebhookStatus(customer, status.getStatus(), errorCode, errorMessage);
        }
        campaignRecipientRepository.findByWamid(status.getId()).ifPresent(recipient -> {
            recipient.setStatus(normalized);
            recipient.setErrorCode(errorCode);
            recipient.setErrorMessage(errorMessage);
            recipient.setRetryable(false);
            campaignRecipientRepository.save(recipient);
        });

        Long campaignId = messageRecordRepository.findByWaMessageId(status.getId())
                .map(MessageRecord::getCampaignId)
                .or(() -> campaignRecipientRepository.findByWamid(status.getId()).map(CampaignRecipient::getCampaignId))
                .orElse(null);
        messageEventRepository.save(MessageEvent.builder()
                .companyId(customer != null ? customer.getCompanyId() : Tenants.currentCompanyId())
                .customerId(customer != null ? customer.getId() : null)
                .campaignId(campaignId)
                .wamid(status.getId())
                .status(normalized)
                .errorCode(errorCode)
                .errorMessage(errorMessage)
                .build());
    }

    private void logPayload(WhatsAppWebhookPayload payload) {
        try {
            log.info("Webhook event payload: {}", objectMapper.writeValueAsString(payload));
        } catch (JsonProcessingException ex) {
            log.info("Webhook event payload: {}", payload);
        }
    }

    private Optional<IncomingMessageDto> extractMessage(WhatsAppWebhookMessage message) {
        if (message.getFrom() == null || message.getText() == null || message.getText().getBody() == null) {
            log.debug("Webhook event skipped: non-text or incomplete message id={}", message.getId());
            return Optional.empty();
        }

        LocalDateTime timestamp = parseTimestamp(message.getTimestamp());

        log.info(
                "Webhook event parsed: mobile={}, messageId={}, timestamp={}",
                message.getFrom(),
                message.getId(),
                timestamp);

        return Optional.of(IncomingMessageDto.builder()
                .mobile(message.getFrom())
                .message(message.getText().getBody())
                .timestamp(timestamp)
                .build());
    }

    private LocalDateTime parseTimestamp(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) {
            return LocalDateTime.now(ZoneOffset.UTC);
        }

        try {
            return LocalDateTime.ofInstant(
                    Instant.ofEpochSecond(Long.parseLong(timestamp)),
                    ZoneOffset.UTC);
        } catch (NumberFormatException ex) {
            log.warn("Invalid webhook timestamp '{}', using current time", timestamp);
            return LocalDateTime.now(ZoneOffset.UTC);
        }
    }

    private void handleIncomingMessage(IncomingMessageDto incoming) {
        conversationService.saveInbound(incoming.getMobile(), incoming.getMessage(), incoming.getTimestamp());
        Customer customer = findCustomer(incoming.getMobile());
        if (customer != null) {
            eligibilityService.onInbound(customer, incoming.getMessage());
            messageEventRepository.save(MessageEvent.builder()
                    .companyId(customer.getCompanyId())
                    .customerId(customer.getId())
                    .wamid(null)
                    .status("REPLIED")
                    .build());
        }

        try {
            whatsAppService.sendAutoReply(incoming.getMobile());
        } catch (Exception ex) {
            log.error("Auto reply failed for mobile={}: {}", incoming.getMobile(), ex.getMessage(), ex);
        }
    }

    private Customer findCustomer(String mobile) {
        if (mobile == null) {
            return null;
        }
        String digits = mobile.replaceAll("\\D", "");
        return customerRepository.findByMobile(digits)
                .or(() -> customerRepository.findByMobile("91" + digits))
                .orElse(null);
    }

    @SuppressWarnings("unchecked")
    private String firstErrorCode(List<Map<String, Object>> errors) {
        if (errors == null || errors.isEmpty()) {
            return null;
        }
        Object code = errors.get(0).get("code");
        return code != null ? String.valueOf(code) : metaErrors.extractErrorCode(String.valueOf(errors.get(0)));
    }
}
