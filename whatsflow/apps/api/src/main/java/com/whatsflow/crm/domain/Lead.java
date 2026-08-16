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
@Table(name = "leads")
public class Lead extends TenantEntity {

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "conversation_id")
    private UUID conversationId;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(nullable = false, length = 64)
    private String source = "WHATSAPP";

    @Column(nullable = false, length = 32)
    private String status = "NEW";

    @Column(nullable = false)
    private int score = 0;

    @Column(name = "assigned_agent_id")
    private UUID assignedAgentId;

    @Column(length = 32)
    private String priority = "MEDIUM";

    @Column(name = "estimated_value")
    private BigDecimal estimatedValue;

    @Column(name = "actual_value")
    private BigDecimal actualValue;

    @Column(name = "converted_at")
    private Instant convertedAt;

    @Column(length = 64)
    private String intent;
}
