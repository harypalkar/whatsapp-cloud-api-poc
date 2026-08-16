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
@Table(name = "campaign_approval_history")
public class CampaignApprovalHistory extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "approval_id")
    private UUID approvalId;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(length = 1000)
    private String reason;
}
