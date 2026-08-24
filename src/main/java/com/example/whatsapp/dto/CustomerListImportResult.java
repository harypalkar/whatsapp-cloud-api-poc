package com.example.whatsapp.dto;

import com.example.whatsapp.entity.Customer;
import lombok.Builder;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Builder
public class CustomerListImportResult {

    @Builder.Default
    private List<Customer> customers = new ArrayList<>();

    @Builder.Default
    private List<Long> customerIds = new ArrayList<>();

    @Builder.Default
    private List<String> skipped = new ArrayList<>();

    private int created;
    private int updated;
}
