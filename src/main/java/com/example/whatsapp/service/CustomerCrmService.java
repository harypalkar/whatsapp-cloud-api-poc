package com.example.whatsapp.service;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.dto.CustomerListImportResult;
import com.example.whatsapp.dto.CustomerUpsertRequest;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.exception.BusinessException;
import com.example.whatsapp.exception.ResourceNotFoundException;
import com.example.whatsapp.repository.CustomerRepository;
import com.example.whatsapp.tenant.Tenants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomerCrmService {

    private final CustomerRepository customerRepository;
    private final MarketingEligibilityService eligibilityService;
    private final MarketingSendPolicyService policyService;
    private final ExcelCustomerListParser excelCustomerListParser;

    public Page<Customer> search(String q, int page, int size) {
        Long companyId = Tenants.currentCompanyId();
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        if (!StringUtils.hasText(q)) {
            return customerRepository.findByCompanyId(companyId, pageable);
        }
        return customerRepository.findByCompanyIdAndNameContainingIgnoreCaseOrCompanyIdAndMobileContaining(
                companyId, q.trim(), companyId, q.trim(), pageable);
    }

    public Customer get(Long id) {
        return customerRepository.findByCompanyIdAndId(Tenants.currentCompanyId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found: " + id));
    }

    @Transactional
    public Customer create(CustomerUpsertRequest request) {
        Long companyId = Tenants.currentCompanyId();
        String mobile = normalizeMobile(request.getMobile());
        if (!policyService.isValidMobile(mobile)) {
            throw new BusinessException("Invalid WhatsApp number", HttpStatus.BAD_REQUEST);
        }
        if (customerRepository.findByCompanyIdAndMobile(companyId, mobile).isPresent()) {
            throw new BusinessException("Customer already exists for this company", HttpStatus.CONFLICT);
        }
        Customer customer = apply(Customer.builder().companyId(companyId).build(), request, mobile);
        return customerRepository.save(customer);
    }

    @Transactional
    public Customer update(Long id, CustomerUpsertRequest request) {
        Customer customer = get(id);
        return customerRepository.save(apply(customer, request, normalizeMobile(request.getMobile())));
    }

    @Transactional
    public void delete(Long id) {
        customerRepository.delete(get(id));
    }

    @Transactional
    public List<Customer> importCsv(MultipartFile file) {
        return importCustomerList(file).getCustomers();
    }

    @Transactional
    public CustomerListImportResult importCustomerList(MultipartFile file) {
        List<Customer> imported = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        int created = 0;
        int updated = 0;
        for (CustomerUpsertRequest req : excelCustomerListParser.parse(file)) {
            try {
                Long companyId = Tenants.currentCompanyId();
                String mobile = normalizeMobile(req.getMobile());
                boolean exists = customerRepository.findByCompanyIdAndMobile(companyId, mobile).isPresent();
                imported.add(createOrUpdate(req));
                if (exists) {
                    updated++;
                } else {
                    created++;
                }
            } catch (Exception ex) {
                skipped.add((req.getMobile() == null ? "" : req.getMobile()) + " — " + ex.getMessage());
            }
        }
        return CustomerListImportResult.builder()
                .customers(imported)
                .customerIds(imported.stream().map(Customer::getId).toList())
                .skipped(skipped)
                .created(created)
                .updated(updated)
                .build();
    }

    @Transactional
    public Customer createOrUpdate(CustomerUpsertRequest request) {
        Long companyId = Tenants.currentCompanyId();
        String mobile = normalizeMobile(request.getMobile());
        return customerRepository.findByCompanyIdAndMobile(companyId, mobile)
                .map(existing -> customerRepository.save(apply(existing, request, mobile)))
                .orElseGet(() -> create(request));
    }

    @Transactional
    public Customer changeOptIn(Long id, boolean optIn, String source) {
        Customer customer = get(id);
        return optIn ? eligibilityService.optIn(customer, source) : eligibilityService.optOut(customer);
    }

    private Customer apply(Customer customer, CustomerUpsertRequest request, String mobile) {
        String name = StringUtils.hasText(request.getName()) ? request.getName().trim() : "Customer";
        customer.setName(name);
        customer.setMobile(mobile);
        customer.setEmail(request.getEmail());
        customer.setCountry(request.getCountry());
        customer.setTags(request.getTags());
        boolean optIn = request.getMarketingOptIn() == null || request.getMarketingOptIn();
        customer.setMarketingOptIn(optIn);
        customer.setOptedIn(optIn);
        if (optIn) {
            customer.setMarketingOptInAt(LocalDateTime.now());
            customer.setMarketingOptInSource(
                    StringUtils.hasText(request.getMarketingOptInSource()) ? request.getMarketingOptInSource() : "ui");
        } else {
            customer.setMarketingOptOutAt(LocalDateTime.now());
            customer.setMarketingEligibility(MarketingEligibility.OPTED_OUT);
        }
        if (request.getMarketingEligibility() != null && optIn) {
            customer.setMarketingEligibility(request.getMarketingEligibility());
        } else if (customer.getMarketingEligibility() == null && optIn) {
            customer.setMarketingEligibility(MarketingEligibility.WAITING_FOR_ENGAGEMENT);
        }
        return customer;
    }

    public static String normalizeMobile(String mobile) {
        String digits = mobile == null ? "" : mobile.replaceAll("\\D", "");
        if (digits.length() == 10) {
            digits = "91" + digits;
        }
        return digits;
    }

}
