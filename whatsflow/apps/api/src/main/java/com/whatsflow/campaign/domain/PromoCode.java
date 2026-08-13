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
@Table(name = "promo_codes")
public class PromoCode extends TenantEntity {

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(nullable = false, length = 64)
    private String code;

    @Column(length = 255)
    private String description;

    @Column(name = "discount_type", length = 32)
    private String discountType = "PERCENT";

    @Column(name = "discount_value")
    private Double discountValue = 20.0;

    @Column(name = "start_date")
    private Instant startDate;

    @Column(name = "end_date")
    private Instant endDate;

    @Column(name = "usage_limit")
    private Integer usageLimit = 1000;

    @Column(name = "usage_count", nullable = false)
    private int usageCount = 0;

    @Column(nullable = false, length = 32)
    private String status = "ACTIVE";
}
