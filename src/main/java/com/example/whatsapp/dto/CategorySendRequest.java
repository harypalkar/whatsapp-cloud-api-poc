package com.example.whatsapp.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class CategorySendRequest {

    @NotBlank
    private String mobile;

    private Long customerId;
    private String customerName;

    @NotBlank
    private String templateName;

    private String language = "en";
    private List<String> bodyParameters = new ArrayList<>();
    private Long campaignId;
}
