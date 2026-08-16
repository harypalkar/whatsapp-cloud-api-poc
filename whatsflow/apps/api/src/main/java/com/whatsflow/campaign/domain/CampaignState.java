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
@Table(name = "campaign_states")
public class CampaignState extends TenantEntity {

    @Column(name = "campaign_id", nullable = false)
    private UUID campaignId;

    @Column(name = "campaign_version_id", nullable = false)
    private UUID campaignVersionId;

    @Column(name = "execution_id")
    private UUID executionId;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "current_node_id", length = 128)
    private String currentNodeId;

    @Column(nullable = false, length = 32)
    private String state = "NOT_STARTED";

    @Column(name = "last_message_id")
    private UUID lastMessageId;

    @Column(name = "last_reply_id")
    private UUID lastReplyId;

    @Column(name = "last_provider_message_id")
    private String lastProviderMessageId;

    @Column(name = "last_sent_node_id", length = 128)
    private String lastSentNodeId;

    @Column(length = 128)
    private String interest;

    @Column(name = "product_interest", length = 128)
    private String productInterest;

    @Column(name = "selected_option")
    private String selectedOption;

    @Column(name = "selected_at")
    private Instant selectedAt;

    @Column(name = "last_activity_at")
    private Instant lastActivityAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "failure_reason", length = 1000)
    private String failureReason;
}
