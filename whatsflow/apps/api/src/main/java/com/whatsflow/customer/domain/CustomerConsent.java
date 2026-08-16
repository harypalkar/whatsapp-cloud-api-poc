package com.whatsflow.customer.domain;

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
@Table(name = "customer_consents")
public class CustomerConsent extends TenantEntity {

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(nullable = false, length = 32)
    private String channel = "WHATSAPP";

    @Column(nullable = false)
    private boolean consented = true;

    @Column(length = 64)
    private String source;

    @Column(name = "consented_at")
    private Instant consentedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;
}
