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
@Table(name = "campaign_versions")
public class CampaignVersion extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "version_no", nullable = false)
    private int versionNo = 1;

    @Column(name = "flow_json", nullable = false, columnDefinition = "TEXT")
    private String flowJson;

    @Column(nullable = false, length = 32)
    private String status = "DRAFT";

    @Column(name = "published_at")
    private Instant publishedAt;
}
