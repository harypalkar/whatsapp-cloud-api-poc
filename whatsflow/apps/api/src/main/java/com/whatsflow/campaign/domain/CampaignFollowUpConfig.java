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
@Table(name = "campaign_follow_up_configs")
public class CampaignFollowUpConfig extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "wait_minutes", nullable = false)
    private int waitMinutes = 1440;

    @Column(name = "template_name")
    private String templateName;

    @Column(name = "message_body")
    private String messageBody;

    @Column(nullable = false)
    private boolean enabled = true;
}
