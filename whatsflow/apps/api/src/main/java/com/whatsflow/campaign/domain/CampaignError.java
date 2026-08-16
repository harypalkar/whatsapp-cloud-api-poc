package com.whatsflow.campaign.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "campaign_errors")
public class CampaignError extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "campaign_recipient_id")
    private UUID campaignRecipientId;

    @Column(name = "meta_message_id", length = 128)
    private String metaMessageId;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    @Column(nullable = false)
    private boolean retryable = false;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;
}
