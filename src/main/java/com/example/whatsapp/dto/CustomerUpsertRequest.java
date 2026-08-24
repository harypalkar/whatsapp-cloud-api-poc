package com.example.whatsapp.dto;

import com.example.whatsapp.domain.MarketingEligibility;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CustomerUpsertRequest {

    private String name;

    @NotBlank
    private String mobile;

    private String email;
    private String country;
    private String tags;
    private Boolean marketingOptIn;
    private String marketingOptInSource;
    private MarketingEligibility marketingEligibility;
}
