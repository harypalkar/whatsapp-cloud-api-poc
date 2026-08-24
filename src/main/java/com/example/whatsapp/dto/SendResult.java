package com.example.whatsapp.dto;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.domain.TemplateCategory;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SendResult {

    private Long customerId;
    private String mobile;
    private Long campaignId;
    private String templateName;
    private TemplateCategory category;
    private String status;
    private String wamid;
    private String metaErrorCode;
    private String metaErrorMessage;
    private boolean retryable;
    private MarketingEligibility customerEligibility;
    private String skipReason;
}
