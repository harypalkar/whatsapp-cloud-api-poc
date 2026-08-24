package com.example.whatsapp.dto;

import com.example.whatsapp.domain.TemplateCategory;
import com.example.whatsapp.domain.TemplateStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class TemplateUpsertRequest {

    @NotBlank
    private String name;

    @NotNull
    private TemplateCategory category;

    private String language = "en";
    private TemplateStatus status;
    private String metaTemplateId;
    private String header;
    @NotBlank
    private String body;
    private String footer;
    private String variablesJson;
    private String buttonsJson;
}
