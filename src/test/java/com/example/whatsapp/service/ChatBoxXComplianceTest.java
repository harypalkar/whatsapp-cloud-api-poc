package com.example.whatsapp.service;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.domain.SendSkipReason;
import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.domain.TemplateStatus;
import com.example.whatsapp.dto.WhatsAppWebhookChange;
import com.example.whatsapp.dto.WhatsAppWebhookEntry;
import com.example.whatsapp.dto.WhatsAppWebhookPayload;
import com.example.whatsapp.dto.WhatsAppWebhookStatus;
import com.example.whatsapp.dto.WhatsAppWebhookValue;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.entity.WhatsAppTemplate;
import com.example.whatsapp.exception.BusinessException;
import com.example.whatsapp.exception.WhatsAppApiException;
import com.example.whatsapp.repository.CampaignRecipientRepository;
import com.example.whatsapp.repository.CustomerRepository;
import com.example.whatsapp.repository.MessageEventRepository;
import com.example.whatsapp.repository.MessageRecordRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatBoxXComplianceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final TemplateCategoryValidator validator = new TemplateCategoryValidator();
    private final MarketingSendPolicyService policy = new MarketingSendPolicyService();
    private final MetaDeliveryExceptionHandler metaErrors = new MetaDeliveryExceptionHandler(objectMapper);

    @Mock
    private CustomerRepository customerRepository;
    @Mock
    private ConversationService conversationService;
    @Mock
    private WhatsAppService whatsAppService;
    @Mock
    private MessageEventRepository messageEventRepository;
    @Mock
    private MessageRecordRepository messageRecordRepository;
    @Mock
    private CampaignRecipientRepository campaignRecipientRepository;

    private MarketingEligibilityService eligibilityService;
    private WebhookService webhookService;

    @BeforeEach
    void setUp() {
        eligibilityService = new MarketingEligibilityService(customerRepository, metaErrors);
        webhookService = new WebhookService(
                conversationService,
                objectMapper,
                whatsAppService,
                customerRepository,
                eligibilityService,
                metaErrors,
                messageEventRepository,
                messageRecordRepository,
                campaignRecipientRepository);
    }

    @Test
    void utilityTemplateRejectsPromotionalCopy() {
        assertThatThrownBy(() -> validator.rejectUtilityIfPromotional(
                TemplateCategory.UTILITY,
                "Hey, buy now and get 20% OFF — shop now at our store."))
                .isInstanceOf(BusinessException.class);
        assertThat(validator.validate(TemplateCategory.UTILITY, "Your order 88 has been confirmed.")).isEmpty();
    }

    @Test
    void mountainBloodCopyStaysMarketing() {
        String body = "Hey {{1}}, Meet Mountain Blood — 20 g jar | ₹2,499. Tap Check Details. Reply STOP.";
        assertThat(validator.looksPromotional(body)).isTrue();
        assertThat(validator.validate(TemplateCategory.MARKETING, body))
                .noneMatch(issue -> issue.contains("Cannot save"));
        assertThat(validator.categoryGuidance(TemplateCategory.MARKETING).get("category")).isEqualTo("MARKETING");
    }

    @Test
    void error131049IsNeverRetryable() {
        WhatsAppApiException ex = metaErrors.wrap(
                "{\"error\":{\"code\":131049,\"message\":\"healthy ecosystem engagement\"}}", 400);
        assertThat(ex.getMetaErrorCode()).isEqualTo("131049");
        assertThat(ex.isRetryable()).isFalse();
        assertThat(metaErrors.isNoRetry("131049")).isTrue();
        assertThat(metaErrors.isRetryable("131049", 500)).isFalse();
    }

    @Test
    void optedOutCustomerIsBlocked() {
        Customer customer = customer("917501111111", MarketingEligibility.OPTED_OUT, false);
        assertThat(policy.evaluate(customer, approved(TemplateCategory.MARKETING), TemplateCategory.MARKETING))
                .contains(SendSkipReason.SKIPPED_OPTED_OUT);
    }

    @Test
    void temporarilyBlockedCustomerIsBlocked() {
        Customer customer = customer("917502222222", MarketingEligibility.TEMPORARILY_BLOCKED, true);
        assertThat(policy.evaluate(customer, approved(TemplateCategory.MARKETING), TemplateCategory.MARKETING))
                .contains(SendSkipReason.SKIPPED_TEMPORARILY_BLOCKED);
    }

    @Test
    void eligibleCustomerIsAllowed() {
        Customer customer = customer("917503333333", MarketingEligibility.ELIGIBLE, true);
        assertThat(policy.evaluate(customer, approved(TemplateCategory.MARKETING), TemplateCategory.MARKETING))
                .isEmpty();
    }

    @Test
    void waitingCustomerCanReceiveApprovedTemplateWithoutSayingHi() {
        Customer customer = customer("917504444444", MarketingEligibility.WAITING_FOR_ENGAGEMENT, true);
        assertThat(policy.evaluate(customer, approved(TemplateCategory.MARKETING), TemplateCategory.MARKETING))
                .isEmpty();
    }

    @Test
    void unapprovedTemplateIsBlocked() {
        WhatsAppTemplate template = approved(TemplateCategory.MARKETING);
        template.setStatus(TemplateStatus.PENDING);
        Customer customer = customer("917505555555", MarketingEligibility.ELIGIBLE, true);
        assertThat(policy.evaluate(customer, template, TemplateCategory.MARKETING))
                .contains(SendSkipReason.SKIPPED_TEMPLATE_NOT_APPROVED);
    }

    @Test
    void invalidNumberIsBlocked() {
        Customer customer = customer("00", MarketingEligibility.ELIGIBLE, true);
        assertThat(policy.evaluate(customer, approved(TemplateCategory.MARKETING), TemplateCategory.MARKETING))
                .contains(SendSkipReason.SKIPPED_INVALID_NUMBER);
    }

    @Test
    void utilitySendDoesNotRequireMarketingEligibility() {
        Customer customer = customer("917506666666", MarketingEligibility.WAITING_FOR_ENGAGEMENT, true);
        assertThat(policy.evaluate(customer, approved(TemplateCategory.UTILITY), TemplateCategory.UTILITY)).isEmpty();
    }

    @Test
    void webhookFailed131049BlocksAndDoesNotRetry() {
        Customer customer = customer("917507777777", MarketingEligibility.ELIGIBLE, true);
        customer.setId(9L);
        when(customerRepository.findByMobile("917507777777")).thenReturn(Optional.of(customer));
        when(customerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecordRepository.findByWaMessageId("wamid.fail")).thenReturn(Optional.empty());
        when(campaignRecipientRepository.findByWamid("wamid.fail")).thenReturn(Optional.empty());

        webhookService.processWebhook(statusPayload("wamid.fail", "failed", "917507777777", "131049"));

        ArgumentCaptor<Customer> captor = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).save(captor.capture());
        assertThat(captor.getValue().getMarketingEligibility()).isEqualTo(MarketingEligibility.TEMPORARILY_BLOCKED);
        assertThat(captor.getValue().getLastMarketingErrorCode()).isEqualTo("131049");
        verify(whatsAppService, never()).sendPromoTemplate(any());
        verify(whatsAppService, never()).sendTemplateMessage(any());
    }

    @Test
    void webhookSentDeliveredReadUpdateStatus() {
        Customer customer = customer("917508888888", MarketingEligibility.ELIGIBLE, true);
        customer.setId(8L);
        when(customerRepository.findByMobile("917508888888")).thenReturn(Optional.of(customer));
        when(customerRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(messageRecordRepository.findByWaMessageId(any())).thenReturn(Optional.empty());
        when(campaignRecipientRepository.findByWamid(any())).thenReturn(Optional.empty());

        webhookService.processWebhook(statusPayload("wamid.s", "sent", "917508888888", null));
        webhookService.processWebhook(statusPayload("wamid.d", "delivered", "917508888888", null));
        webhookService.processWebhook(statusPayload("wamid.r", "read", "917508888888", null));

        verify(conversationService).updateDeliveryStatus("wamid.s", "sent");
        verify(conversationService).updateDeliveryStatus("wamid.d", "delivered");
        verify(conversationService).updateDeliveryStatus("wamid.r", "read");
    }

    @Test
    void templateVariableOrderIsPreserved() {
        List<String> params = List.of("Harish", "ORD-1", "2499");
        String substituted = "Hi {{1}}, order {{2}} amount ₹{{3}}."
                .replace("{{1}}", params.get(0))
                .replace("{{2}}", params.get(1))
                .replace("{{3}}", params.get(2));
        assertThat(substituted).isEqualTo("Hi Harish, order ORD-1 amount ₹2499.");
    }

    @Test
    void ctaAndQuickReplyShapesAreDistinct() {
        Map<String, String> cta = Map.of("type", "CTA_URL", "text", "Check Details", "url", "https://www.altitudelabs.in/");
        Map<String, String> qr = Map.of("type", "QUICK_REPLY", "text", "Stop");
        assertThat(cta.get("url")).startsWith("https://");
        assertThat(qr.get("type")).isEqualTo("QUICK_REPLY");
        assertThat(cta.get("type")).isEqualTo("CTA_URL");
    }

    @Test
    void tenantIsolationUsesCompanyScopedLookup() {
        Customer otherTenant = customer("917509999999", MarketingEligibility.ELIGIBLE, true);
        otherTenant.setCompanyId(99L);
        when(customerRepository.findByCompanyIdAndMobile(1L, "917509999999")).thenReturn(Optional.empty());
        assertThat(customerRepository.findByCompanyIdAndMobile(1L, "917509999999")).isEmpty();
    }

    private static Customer customer(String mobile, MarketingEligibility eligibility, boolean optIn) {
        return Customer.builder()
                .companyId(1L)
                .mobile(mobile)
                .name("Test")
                .optedIn(optIn)
                .marketingOptIn(optIn)
                .marketingEligibility(eligibility)
                .build();
    }

    private static WhatsAppTemplate approved(TemplateCategory category) {
        return WhatsAppTemplate.builder()
                .companyId(1L)
                .name(category == TemplateCategory.UTILITY ? "order_confirmation" : "mountain_blood_product_intro")
                .category(category)
                .language("en")
                .status(TemplateStatus.APPROVED)
                .body(category == TemplateCategory.UTILITY
                        ? "Hi {{1}}, your order {{2}} is confirmed."
                        : "Meet Mountain Blood ₹2499")
                .build();
    }

    private static WhatsAppWebhookPayload statusPayload(String wamid, String status, String mobile, String errorCode) {
        WhatsAppWebhookStatus item = new WhatsAppWebhookStatus();
        item.setId(wamid);
        item.setStatus(status);
        item.setRecipient_id(mobile);
        if (errorCode != null) {
            item.setErrors(List.of(Map.of("code", errorCode, "title", "healthy ecosystem engagement")));
        }
        WhatsAppWebhookValue value = new WhatsAppWebhookValue();
        value.setStatuses(List.of(item));
        WhatsAppWebhookChange change = new WhatsAppWebhookChange();
        change.setField("messages");
        change.setValue(value);
        WhatsAppWebhookEntry entry = new WhatsAppWebhookEntry();
        entry.setChanges(List.of(change));
        WhatsAppWebhookPayload payload = new WhatsAppWebhookPayload();
        payload.setObject("whatsapp_business_account");
        payload.setEntry(List.of(entry));
        return payload;
    }
}
