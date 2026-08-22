package com.whatsflow.customer.domain;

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
@Table(name = "customer_marketing_eligibility_history")
public class CustomerMarketingEligibilityHistory extends TenantEntity {

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "previous_status", length = 32)
    private String previousStatus;

    @Column(name = "new_status", nullable = false, length = 32)
    private String newStatus;

    @Column(length = 500)
    private String reason;

    @Column(length = 32)
    private String provider;

    @Column(name = "provider_error_code", length = 32)
    private String providerErrorCode;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(name = "metadata_json", columnDefinition = "TEXT")
    private String metadataJson;
}
