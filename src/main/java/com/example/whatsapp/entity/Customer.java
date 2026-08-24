package com.example.whatsapp.entity;

import com.example.whatsapp.domain.MarketingEligibility;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "customers")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id")
    private Long companyId;

    @Column(nullable = false, length = 20, unique = true)
    private String mobile;

    @Column(length = 255)
    private String name;

    @Column(length = 255)
    private String email;

    @Column(length = 64)
    private String country;

    @Column(length = 512)
    private String tags;

    @Column(name = "opted_in", nullable = false)
    private Boolean optedIn;

    @Enumerated(EnumType.STRING)
    @Column(name = "marketing_eligibility", nullable = false, length = 40)
    private MarketingEligibility marketingEligibility;

    @Column(name = "marketing_opt_in", nullable = false)
    private Boolean marketingOptIn;

    @Column(name = "marketing_opt_in_at")
    private LocalDateTime marketingOptInAt;

    @Column(name = "marketing_opt_in_source", length = 128)
    private String marketingOptInSource;

    @Column(name = "marketing_opt_out_at")
    private LocalDateTime marketingOptOutAt;

    @Column(name = "last_inbound_at")
    private LocalDateTime lastInboundAt;

    @Column(name = "last_outbound_at")
    private LocalDateTime lastOutboundAt;

    @Column(name = "last_marketing_sent_at")
    private LocalDateTime lastMarketingSentAt;

    @Column(name = "last_marketing_delivered_at")
    private LocalDateTime lastMarketingDeliveredAt;

    @Column(name = "last_marketing_failed_at")
    private LocalDateTime lastMarketingFailedAt;

    @Column(name = "last_marketing_error_code", length = 32)
    private String lastMarketingErrorCode;

    @Column(name = "last_delivery_status", length = 50)
    private String lastDeliveryStatus;

    @Column(name = "last_restricted_at")
    private LocalDateTime lastRestrictedAt;

    @Column(name = "last_restricted_reason", length = 512)
    private String lastRestrictedReason;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (optedIn == null) {
            optedIn = true;
        }
        if (marketingOptIn == null) {
            marketingOptIn = Boolean.TRUE.equals(optedIn);
        }
        if (marketingEligibility == null) {
            marketingEligibility = Boolean.TRUE.equals(marketingOptIn)
                    ? MarketingEligibility.WAITING_FOR_ENGAGEMENT
                    : MarketingEligibility.OPTED_OUT;
        }
    }
}
