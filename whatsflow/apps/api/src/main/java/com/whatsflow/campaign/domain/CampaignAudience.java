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
@Table(name = "campaign_audiences")
public class CampaignAudience extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(nullable = false)
    private String name;

    @Column(name = "source_type", nullable = false, length = 32)
    private String sourceType = "CRM";

    @Column(name = "segment_id")
    private UUID segmentId;

    @Column(name = "filter_json", columnDefinition = "TEXT")
    private String filterJson;

    @Column(name = "total_count", nullable = false)
    private int totalCount = 0;

    @Column(name = "valid_count", nullable = false)
    private int validCount = 0;

    @Column(name = "invalid_count", nullable = false)
    private int invalidCount = 0;

    @Column(name = "duplicate_count", nullable = false)
    private int duplicateCount = 0;

    @Column(name = "opted_out_count", nullable = false)
    private int optedOutCount = 0;

    @Column(name = "blacklisted_count", nullable = false)
    private int blacklistedCount = 0;

    @Column(name = "eligible_count", nullable = false)
    private int eligibleCount = 0;
}
