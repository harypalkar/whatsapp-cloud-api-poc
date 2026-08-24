package com.example.whatsapp.service;

import com.example.whatsapp.domain.MarketingEligibility;
import com.example.whatsapp.entity.Customer;
import com.example.whatsapp.repository.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class MarketingEligibilityService {

    private final CustomerRepository customerRepository;
    private final MetaDeliveryExceptionHandler metaErrors;

    public MarketingEligibility current(Customer customer) {
        if (customer == null) {
            return MarketingEligibility.WAITING_FOR_ENGAGEMENT;
        }
        if (Boolean.FALSE.equals(customer.getMarketingOptIn()) || Boolean.FALSE.equals(customer.getOptedIn())) {
            return MarketingEligibility.OPTED_OUT;
        }
        return customer.getMarketingEligibility() != null
                ? customer.getMarketingEligibility()
                : MarketingEligibility.WAITING_FOR_ENGAGEMENT;
    }

    @Transactional
    public Customer onInbound(Customer customer, String body) {
        if (customer == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        customer.setLastInboundAt(now);
        if (isStop(body)) {
            customer.setMarketingOptIn(false);
            customer.setOptedIn(false);
            customer.setMarketingOptOutAt(now);
            customer.setMarketingEligibility(MarketingEligibility.OPTED_OUT);
        } else {
            customer.setMarketingEligibility(MarketingEligibility.ELIGIBLE);
        }
        return customerRepository.save(customer);
    }

    @Transactional
    public Customer onMarketingAccepted(Customer customer) {
        if (customer == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        customer.setLastOutboundAt(now);
        customer.setLastMarketingSentAt(now);
        customer.setLastDeliveryStatus("sent");
        return customerRepository.save(customer);
    }

    @Transactional
    public Customer onWebhookStatus(Customer customer, String status, String errorCode, String errorMessage) {
        if (customer == null) {
            return null;
        }
        String normalized = status == null ? "" : status.toLowerCase();
        customer.setLastDeliveryStatus(normalized);
        if ("delivered".equals(normalized)) {
            customer.setLastMarketingDeliveredAt(LocalDateTime.now());
        }
        if ("failed".equals(normalized)) {
            metaErrors.applyFailedDelivery(customer, errorCode, errorMessage);
        }
        return customerRepository.save(customer);
    }

    @Transactional
    public Customer optOut(Customer customer) {
        LocalDateTime now = LocalDateTime.now();
        customer.setMarketingOptIn(false);
        customer.setOptedIn(false);
        customer.setMarketingOptOutAt(now);
        customer.setMarketingEligibility(MarketingEligibility.OPTED_OUT);
        return customerRepository.save(customer);
    }

    @Transactional
    public Customer optIn(Customer customer, String source) {
        LocalDateTime now = LocalDateTime.now();
        customer.setMarketingOptIn(true);
        customer.setOptedIn(true);
        customer.setMarketingOptInAt(now);
        customer.setMarketingOptInSource(source);
        if (customer.getMarketingEligibility() == MarketingEligibility.OPTED_OUT
                || customer.getMarketingEligibility() == null) {
            customer.setMarketingEligibility(MarketingEligibility.WAITING_FOR_ENGAGEMENT);
        }
        return customerRepository.save(customer);
    }

    private static boolean isStop(String body) {
        if (body == null) {
            return false;
        }
        String t = body.trim();
        return t.equalsIgnoreCase("STOP") || t.equalsIgnoreCase("UNSUBSCRIBE") || t.equalsIgnoreCase("CANCEL");
    }
}
