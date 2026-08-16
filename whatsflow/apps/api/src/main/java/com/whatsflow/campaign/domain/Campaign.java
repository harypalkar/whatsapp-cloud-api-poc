package com.whatsflow.campaign.domain;


import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "campaigns")
public class Campaign extends TenantEntity {

    @Column(nullable = false) private String name;
    @Column(nullable = false, length = 32) private String status = "DRAFT";
    @Column(name = "template_name") private String templateName;
    private String language = "en";
    @Column(name = "promo_code") private String promoCode;
    @Column(name = "scheduled_at") private Instant scheduledAt;
    @Column(name = "recurring_cron") private String recurringCron;
    @Column(name = "whatsapp_account_id") private UUID whatsappAccountId;

    private String description;
    @Column(length = 64) private String objective;
    @Column(length = 32) private String channel = "WHATSAPP";
    @Column(name = "sender_phone_number_id", length = 64) private String senderPhoneNumberId;
    @Column(name = "template_id") private UUID templateId;
    @Column(name = "schedule_type", length = 32) private String scheduleType = "IMMEDIATE";
    @Column(length = 64) private String timezone = "Asia/Kolkata";
    @Column(name = "recurrence_type", length = 32) private String recurrenceType;
    @Column(name = "start_date") private Instant startDate;
    @Column(name = "end_date") private Instant endDate;
    private BigDecimal budget;
    private BigDecimal cost = BigDecimal.ZERO;
    @Column(name = "tracking_params_json", columnDefinition = "TEXT")
    private String trackingParamsJson;
    @Column(name = "approval_required", nullable = false) private boolean approvalRequired = false;
    @Column(name = "rejection_reason", length = 1000) private String rejectionReason;
    @Column(name = "idempotency_key", length = 128) private String idempotencyKey;
    @Column(name = "total_audience", nullable = false) private int totalAudience = 0;
    @Column(name = "eligible_count", nullable = false) private int eligibleCount = 0;
    @Column(name = "sent_count", nullable = false) private int sentCount = 0;
    @Column(name = "delivered_count", nullable = false) private int deliveredCount = 0;
    @Column(name = "read_count", nullable = false) private int readCount = 0;
    @Column(name = "failed_count", nullable = false) private int failedCount = 0;
    @Column(name = "reply_count", nullable = false) private int replyCount = 0;
    @Column(name = "lead_count", nullable = false) private int leadCount = 0;
    @Column(name = "conversion_count", nullable = false) private int conversionCount = 0;
    private BigDecimal revenue = BigDecimal.ZERO;

}
