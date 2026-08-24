package com.example.whatsapp.repository;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.entity.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByMobile(String mobile);

    Optional<Customer> findByCompanyIdAndId(Long companyId, Long id);

    Optional<Customer> findByCompanyIdAndMobile(Long companyId, String mobile);

    boolean existsByMobile(String mobile);

    List<Customer> findByCompanyId(Long companyId);

    Page<Customer> findByCompanyId(Long companyId, Pageable pageable);

    Page<Customer> findByCompanyIdAndNameContainingIgnoreCaseOrCompanyIdAndMobileContaining(
            Long companyId1, String name, Long companyId2, String mobile, Pageable pageable);

    long countByCompanyId(Long companyId);

    long countByCompanyIdAndMarketingEligibility(Long companyId, MarketingEligibility eligibility);

    long countByCompanyIdAndMarketingOptInTrue(Long companyId);
}
