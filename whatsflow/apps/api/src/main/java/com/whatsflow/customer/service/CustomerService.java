package com.whatsflow.customer.service;


import com.whatsflow.common.api.PageResponse;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.domain.MarketingEligibility;
import com.whatsflow.customer.dto.CustomerRequest;
import com.whatsflow.customer.dto.CustomerResponse;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.exception.NotFoundException;
import com.whatsflow.tenant.TenantContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.UUID;

@Service
public class CustomerService {
    private final CustomerRepository repo;
    private final MarketingEligibilityService eligibility;

    public CustomerService(CustomerRepository repo, MarketingEligibilityService eligibility) {
        this.repo = repo;
        this.eligibility = eligibility;
    }

    @Transactional(readOnly = true)
    public PageResponse<CustomerResponse> list(String q, String eligibilityFilter, Pageable pageable) {
        UUID tenantId = TenantContext.requireTenantId();
        Page<Customer> page = (q == null || q.isBlank())
                ? repo.findByTenantIdAndDeletedFalse(tenantId, pageable)
                : repo.findByTenantIdAndDeletedFalseAndNameContainingIgnoreCaseOrTenantIdAndDeletedFalseAndMobileE164Containing(
                        tenantId, q, tenantId, q, pageable);
        if (!StringUtils.hasText(eligibilityFilter) || "ALL".equalsIgnoreCase(eligibilityFilter)) {
            return PageResponse.from(page.map(this::toDto));
        }
        String wanted = MarketingEligibility.normalize(eligibilityFilter, true);
        if ("OPTED_OUT".equalsIgnoreCase(eligibilityFilter)) {
            wanted = MarketingEligibility.OPTED_OUT;
        }
        String match = wanted;
        List<CustomerResponse> filtered = page.getContent().stream()
                .filter(c -> match.equals(MarketingEligibility.normalize(c.getMarketingEligibility(), c.isOptedIn())))
                .map(this::toDto)
                .toList();
        return PageResponse.from(new PageImpl<>(filtered, pageable, filtered.size()));
    }

    @Transactional
    public CustomerResponse create(CustomerRequest req) {
        UUID tenantId = TenantContext.requireTenantId();
        Customer c = new Customer();
        c.setTenantId(tenantId);
        c.setMobileE164(req.mobileE164());
        c.setName(req.name());
        c.setEmail(req.email());
        c.setOptedIn(req.optedIn() == null || req.optedIn());
        c.setMarketingEligibility(c.isOptedIn()
                ? MarketingEligibility.WAITING_FOR_ENGAGEMENT
                : MarketingEligibility.OPTED_OUT);
        return toDto(repo.save(c));
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(UUID id) {
        return toDto(require(id));
    }

    @Transactional
    public CustomerResponse update(UUID id, CustomerRequest req) {
        Customer c = require(id);
        c.setName(req.name());
        c.setEmail(req.email());
        if (req.optedIn() != null) {
            c.setOptedIn(req.optedIn());
            eligibility.onOptedInChanged(c, req.optedIn());
        }
        return toDto(repo.save(c));
    }

    @Transactional
    public void softDelete(UUID id) {
        Customer c = require(id);
        c.setDeleted(true);
        repo.save(c);
    }

    @Transactional
    public CustomerResponse optIn(UUID id, boolean optedIn) {
        Customer c = require(id);
        c.setOptedIn(optedIn);
        eligibility.onOptedInChanged(c, optedIn);
        return toDto(repo.save(c));
    }

    @Transactional
    public CustomerResponse blacklist(UUID id, boolean blacklisted) {
        Customer c = require(id);
        c.setBlacklisted(blacklisted);
        return toDto(repo.save(c));
    }

    private Customer require(UUID id) {
        return repo.findByIdAndTenantIdAndDeletedFalse(id, TenantContext.requireTenantId())
                .orElseThrow(() -> new NotFoundException("Customer not found"));
    }

    private CustomerResponse toDto(Customer c) {
        return new CustomerResponse(
                c.getId(), c.getMobileE164(), c.getName(), c.getEmail(),
                c.isOptedIn(), c.isBlacklisted(), c.getAttributesJson(),
                MarketingEligibility.normalize(c.getMarketingEligibility(), c.isOptedIn()),
                c.getLastEngagementAt(), c.getLastMarketingSentAt(), c.getLastMarketingReplyAt(),
                c.getMarketing131049Count() == null ? 0 : c.getMarketing131049Count(), c.getLastRestrictedAt(), c.getLastRestrictedErrorCode());
    }
}
