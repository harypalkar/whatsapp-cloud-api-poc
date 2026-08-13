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
}
