package com.whatsflow.customer.domain;


import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
@Entity
@Table(name = "customers")
public class Customer extends TenantEntity {

    @Column(name = "mobile_e164", nullable = false, length = 32) private String mobileE164;
    private String name;
    private String email;
    @Column(name = "opted_in", nullable = false) private boolean optedIn = true;
    @Column(nullable = false) private boolean blacklisted = false;
    @Column(name = "attributes_json", columnDefinition = "TEXT") private String attributesJson;

    /** Relayvo CRM decision — Meta remains the authority for actual delivery. */
    @Column(name = "marketing_eligibility", length = 32)
    private String marketingEligibility = "WAITING_FOR_ENGAGEMENT";

    @Column(name = "last_engagement_at")
    private java.time.Instant lastEngagementAt;

    @Column(name = "last_marketing_sent_at")
    private java.time.Instant lastMarketingSentAt;

    @Column(name = "last_marketing_reply_at")
    private java.time.Instant lastMarketingReplyAt;

    @Column(name = "marketing_restriction_count")
    private Integer marketing131049Count = 0;

    @Column(name = "last_restricted_at")
    private java.time.Instant lastRestrictedAt;

    @Column(name = "last_restricted_reason", length = 500)
    private String lastRestrictedReason;

    @Column(name = "last_restricted_error_code", length = 32)
    private String lastRestrictedErrorCode;

    @Column(name = "next_eligibility_check_at")
    private java.time.Instant nextEligibilityCheckAt;

}
