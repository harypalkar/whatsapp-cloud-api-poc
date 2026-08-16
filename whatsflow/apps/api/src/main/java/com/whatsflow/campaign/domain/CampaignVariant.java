package com.whatsflow.campaign.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "campaign_variants")
public class CampaignVariant extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(nullable = false, length = 8)
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "template_name")
    private String templateName;

    @Column(name = "promo_code", length = 64)
    private String promoCode;

    @Column(name = "split_percent", nullable = false)
    private int splitPercent = 50;

    @Column(name = "sent_count", nullable = false)
    private int sentCount = 0;

    @Column(name = "delivered_count", nullable = false)
    private int deliveredCount = 0;

    @Column(name = "read_count", nullable = false)
    private int readCount = 0;

    @Column(name = "reply_count", nullable = false)
    private int replyCount = 0;

    @Column(name = "lead_count", nullable = false)
    private int leadCount = 0;

    @Column(name = "conversion_count", nullable = false)
    private int conversionCount = 0;

    private BigDecimal revenue = BigDecimal.ZERO;
}
