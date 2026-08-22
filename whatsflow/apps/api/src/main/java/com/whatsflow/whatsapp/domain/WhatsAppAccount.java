package com.whatsflow.whatsapp.domain;

import com.whatsflow.common.domain.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "whatsapp_accounts")
public class WhatsAppAccount extends TenantEntity {

    @Column(name = "waba_id", length = 64)
    private String wabaId;

    @Column(name = "phone_number_id", nullable = false, length = 64)
    private String phoneNumberId;

    @Column(name = "business_id", length = 64)
    private String businessId;

    @Column(name = "display_phone", length = 32)
    private String displayPhone;

    @Column(name = "verified_name")
    private String verifiedName;

    @Column(name = "name_status", length = 64)
    private String nameStatus;

    @Column(name = "profile_about", length = 512)
    private String profileAbout;

    @Column(name = "profile_description", length = 1000)
    private String profileDescription;

    @Column(name = "profile_email")
    private String profileEmail;

    @Column(name = "profile_websites_json", columnDefinition = "TEXT")
    private String profileWebsitesJson;

    @Column(name = "profile_address", length = 512)
    private String profileAddress;

    @Column(name = "profile_vertical", length = 64)
    private String profileVertical;

    @Column(name = "profile_picture_url", length = 1024)
    private String profilePictureUrl;

    @Column(name = "profile_synced_at")
    private java.time.Instant profileSyncedAt;

    @Column(name = "access_token_enc", columnDefinition = "TEXT")
    private String accessTokenEnc;

    @Column(name = "webhook_verify_token")
    private String webhookVerifyToken;

    @Column(nullable = false, length = 32)
    private String status = "ACTIVE";
}
