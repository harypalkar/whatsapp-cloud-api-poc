package com.whatsflow.campaign.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "campaign_recipients")
public class CampaignRecipient extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "phone_number", length = 32)
    private String phoneNumber;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(name = "wa_message_id", length = 128)
    private String waMessageId;

    @Column(nullable = false, length = 32)
    private String status = "QUEUED";

    @Column(name = "reply_received", nullable = false)
    private boolean replyReceived = false;

    @Column(name = "replied_at")
    private Instant repliedAt;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "error_code", length = 32)
    private String errorCode;

    @Column(name = "template_id")
    private UUID templateId;

    @Column(name = "variant_id")
    private UUID variantId;

    @Column(name = "execution_id")
    private UUID executionId;

    @Column(name = "queued_at")
    private Instant queuedAt;

    @Column(name = "processing_at")
    private Instant processingAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "failed_at")
    private Instant failedAt;

    @Column(name = "lead_id")
    private UUID leadId;

    @Column(name = "conversion_id")
    private UUID conversionId;

    @Column(length = 64)
    private String intent;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;
}
