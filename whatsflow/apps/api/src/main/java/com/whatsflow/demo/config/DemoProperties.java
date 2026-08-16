package com.whatsflow.demo.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "whatsflow.demo")
public class DemoProperties {
    /** Maps to DEMO_MODE env via whatsflow.demo.enabled */
    private boolean enabled = false;
    private String email = "demo@whatsflow.ai";
    private String password = "Demo@123";
    private String fullName = "Demo Agent";
    private String companyName = "Altitude Labs";
    /** @deprecated prefer customer1 */
    private String primaryCustomerPhone = "917506426501";
    private String primaryCustomerName = "Harish";
    /** DEMO_CUSTOMER_1 / 2 / 3 — never hardcode beyond defaults for local only */
    private String customer1 = "917506426501";
    private String customer2 = "";
    private String customer3 = "";
    private String promoCode = "WELCOME20";
    private String campaignName = "Altitude Welcome Promo";
    private String templateName = "altitude_welcome_promo";
    private int customers = 500;
    private int campaigns = 20;
    private int conversations = 150;
    private int forms = 10;

    public String resolveCustomer1() {
        if (customer1 != null && !customer1.isBlank()) return digits(customer1);
        return digits(primaryCustomerPhone);
    }

    public String resolveCustomer2() {
        return customer2 == null || customer2.isBlank() ? null : digits(customer2);
    }

    public String resolveCustomer3() {
        return customer3 == null || customer3.isBlank() ? null : digits(customer3);
    }

    private static String digits(String s) {
        return s.replaceAll("\\D", "");
    }
}
