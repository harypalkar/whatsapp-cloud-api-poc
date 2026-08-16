package com.whatsflow.crm.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "conversions")
public class Conversion extends TenantEntity {

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "lead_id")
    private UUID leadId;

    @Column(name = "campaign_recipient_id")
    private UUID campaignRecipientId;

    @Column(nullable = false)
    private BigDecimal amount = BigDecimal.ZERO;

    @Column(nullable = false, length = 3)
    private String currency = "INR";

    @Column(length = 64)
    private String source = "CAMPAIGN";

    @Column(name = "converted_at", nullable = false)
    private Instant convertedAt = Instant.now();

    @Column(name = "metadata_json")
    private String metadataJson;
}
