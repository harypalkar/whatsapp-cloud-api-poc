package com.example.whatsapp.controller;

import com.example.whatsapp.dto.BulkCustomerOnboardRequest;
import com.example.whatsapp.dto.CustomerOnboardRequest;
import com.example.whatsapp.dto.CustomerListImportResult;
import com.example.whatsapp.dto.CustomerUpsertRequest;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.service.CustomerCrmService;
import com.example.whatsapp.service.CustomerOnboardingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/customers")
@RequiredArgsConstructor
@Tag(name = "Customers", description = "Onboard plus ChatBoxX customer CRM")
public class CustomerOnboardController {

    private final CustomerOnboardingService customerOnboardingService;
    private final CustomerCrmService customerCrmService;

    @PostMapping("/onboard")
    @Operation(summary = "Onboard one customer and send WhatsApp welcome/promo")
    public ResponseEntity<Map<String, Object>> onboard(@Valid @RequestBody CustomerOnboardRequest request) {
        return ResponseEntity.ok(customerOnboardingService.onboard(request));
    }

    @PostMapping("/onboard/bulk")
    @Operation(summary = "Onboard multiple customers and send promos")
    public ResponseEntity<List<Map<String, Object>>> onboardBulk(
            @Valid @RequestBody BulkCustomerOnboardRequest request) {
        return ResponseEntity.ok(customerOnboardingService.onboardBulk(request));
    }

    @GetMapping
    @Operation(summary = "List or search customers for the current company")
    public ResponseEntity<?> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        if (page == null && size == null && (q == null || q.isBlank())) {
            return ResponseEntity.ok(customerOnboardingService.listCustomers());
        }
        Page<Customer> result = customerCrmService.search(q, page == null ? 0 : page, size == null ? 20 : size);
        return ResponseEntity.ok(result);
    }

    @PostMapping
    @Operation(summary = "Create a customer (no Hi required for later template send)")
    public ResponseEntity<Customer> create(@Valid @RequestBody CustomerUpsertRequest request) {
        return ResponseEntity.ok(customerCrmService.create(request));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Customer> get(@PathVariable Long id) {
        return ResponseEntity.ok(customerCrmService.get(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Customer> update(@PathVariable Long id, @Valid @RequestBody CustomerUpsertRequest request) {
        return ResponseEntity.ok(customerCrmService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        customerCrmService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/import")
    @Operation(summary = "Add customer numbers from Excel (.xlsx/.xls) or CSV directly into the portal")
    public ResponseEntity<CustomerListImportResult> importList(@RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok(customerCrmService.importCustomerList(file));
    }

    @PostMapping("/{id}/opt-in")
    public ResponseEntity<Customer> optIn(@PathVariable Long id) {
        return ResponseEntity.ok(customerCrmService.changeOptIn(id, true, "ui"));
    }

    @PostMapping("/{id}/opt-out")
    public ResponseEntity<Customer> optOut(@PathVariable Long id) {
        return ResponseEntity.ok(customerCrmService.changeOptIn(id, false, "ui"));
    }
}
