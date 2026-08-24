package com.example.whatsapp.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class CampaignCreateRequest {

    @NotBlank
    private String name;

    @NotBlank
    private String templateName;

    private String language;
    private String promoCode;
    private List<Long> customerIds = new ArrayList<>();
    private List<String> mobiles = new ArrayList<>();
}
