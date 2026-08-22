package com.whatsflow.customer.api;


import com.whatsflow.common.api.ApiResponse;
import com.whatsflow.common.api.PageResponse;
import com.whatsflow.crm.domain.CustomerTimelineEvent;
import com.whatsflow.crm.service.CustomerTimelineService;
import com.whatsflow.customer.dto.CustomerRequest;
import com.whatsflow.customer.dto.CustomerResponse;
import com.whatsflow.customer.service.CustomerService;
import com.whatsflow.customer.service.MarketingEligibilityService;
import com.whatsflow.tenant.TenantContext;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/customers")
@Tag(name = "Customers")
public class CustomerController {
    private final CustomerService service;
    private final CustomerTimelineService timeline;
    private final MarketingEligibilityService eligibility;

    public CustomerController(CustomerService service, CustomerTimelineService timeline,
                              MarketingEligibilityService eligibility) {
        this.service = service;
        this.timeline = timeline;
        this.eligibility = eligibility;
    }

    @GetMapping
    public ApiResponse<PageResponse<CustomerResponse>> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String eligibility,
            Pageable pageable) {
        return ApiResponse.ok(service.list(q, eligibility, pageable));
    }

    @GetMapping("/eligibility/summary")
    public ApiResponse<java.util.Map<String, Object>> eligibilitySummary() {
        return ApiResponse.ok(eligibility.tenantSummary());
    }

    @GetMapping("/{id}/marketing-eligibility")
    public ApiResponse<java.util.Map<String, Object>> marketingEligibility(@PathVariable UUID id) {
        service.get(id);
        return ApiResponse.ok(eligibility.snapshot(id));
    }

    @PostMapping("/{id}/marketing-eligibility/check")
    public ApiResponse<java.util.Map<String, Object>> checkMarketingEligibility(@PathVariable UUID id) {
        service.get(id);
        return ApiResponse.ok(eligibility.check(id));
    }

    @GetMapping("/{id}/marketing-eligibility/history")
    public ApiResponse<java.util.List<com.whatsflow.customer.domain.CustomerMarketingEligibilityHistory>> marketingHistory(
            @PathVariable UUID id) {
        service.get(id);
        return ApiResponse.ok(eligibility.history(id));
    }
    @PostMapping
    public ApiResponse<CustomerResponse> create(@Valid @RequestBody CustomerRequest req) {
        return ApiResponse.ok(service.create(req));
    }
    @GetMapping("/{id}")
    public ApiResponse<CustomerResponse> get(@PathVariable UUID id) { return ApiResponse.ok(service.get(id)); }

    @GetMapping("/{id}/timeline")
    public ApiResponse<List<CustomerTimelineEvent>> timeline(@PathVariable UUID id) {
        service.get(id); // tenant-scoped existence check
        return ApiResponse.ok(timeline.list(TenantContext.requireTenantId(), id));
    }
    @PutMapping("/{id}")
    public ApiResponse<CustomerResponse> update(@PathVariable UUID id, @Valid @RequestBody CustomerRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) { service.softDelete(id); return ApiResponse.ok(null, "Deleted"); }
    @PostMapping("/{id}/opt-in")
    public ApiResponse<CustomerResponse> optIn(@PathVariable UUID id) { return ApiResponse.ok(service.optIn(id, true)); }
    @PostMapping("/{id}/opt-out")
    public ApiResponse<CustomerResponse> optOut(@PathVariable UUID id) { return ApiResponse.ok(service.optIn(id, false)); }
    @PostMapping("/{id}/blacklist")
    public ApiResponse<CustomerResponse> blacklist(@PathVariable UUID id) { return ApiResponse.ok(service.blacklist(id, true)); }
}
