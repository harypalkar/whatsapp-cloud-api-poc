package com.whatsflow.campaign;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.dto.CampaignRequest;
import com.whatsflow.campaign.service.CampaignOrchestrator;
import com.whatsflow.common.domain.OutboxEventRepository;
import com.whatsflow.company.domain.Company;
import com.whatsflow.company.repository.CompanyRepository;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.identity.domain.Role;
import com.whatsflow.identity.domain.UserAccount;
import com.whatsflow.identity.repository.RoleRepository;
import com.whatsflow.identity.repository.UserAccountRepository;
import com.whatsflow.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public abstract class CampaignCamTestBase {

    @Autowired protected CompanyRepository companies;
    @Autowired protected UserAccountRepository users;
    @Autowired protected RoleRepository roles;
    @Autowired protected CustomerRepository customers;
    @Autowired protected CampaignOrchestrator orchestrator;
    @Autowired protected OutboxEventRepository outbox;
    @Autowired protected PasswordEncoder encoder;

    protected UUID tenantId;
    protected UUID userId;
    protected UUID otherTenantId;
    protected Customer c1;
    protected Customer c2;
    protected Customer c3;
    protected Customer optedOut;
    protected Customer blacklisted;
    protected Customer vip;
    protected Campaign campaign;

    @BeforeEach
    void setUpTenant() {
        TenantContext.clear();
        Company company = new Company();
        company.setName("Altitude Labs CAM");
        company.setSlug("altitude-cam-" + UUID.randomUUID().toString().substring(0, 8));
        company.setStatus("ACTIVE");
        company.setOnboardingCompleted(true);
        company.setWhatsappConnected(true);
        companies.save(company);
        tenantId = company.getId();

        Role role = new Role();
        role.setTenantId(tenantId);
        role.setCode("COMPANY_ADMIN");
        role.setName("Admin");
        roles.save(role);

        UserAccount user = new UserAccount();
        user.setTenantId(tenantId);
        user.setEmail("cam-admin-" + UUID.randomUUID().toString().substring(0, 8) + "@test.whatsflow.ai");
        user.setPasswordHash(encoder.encode("Test@12345"));
        user.setFullName("CAM Admin");
        user.setEnabled(true);
        user.setEmailVerified(true);
        users.save(user);
        userId = user.getId();

        TenantContext.setTenantId(tenantId);
        TenantContext.setUserId(userId);
        TenantContext.setRoles(Set.of("COMPANY_ADMIN"));

        c1 = saveCustomer("+917506426501", "Harish", true, false, "PRIMARY");
        c2 = saveCustomer("+917718986249", "Amit", true, false, "PRIMARY");
        c3 = saveCustomer("+917718884343", "Bharat", true, false, "PRIMARY");
        optedOut = saveCustomer("+919811111111", "OptOut", false, false, "OTHER");
        blacklisted = saveCustomer("+919822222222", "Blocked", true, true, "OTHER");
        vip = saveCustomer("+919833333333", "VipUser", true, false, "VIP");

        campaign = orchestrator.create(new CampaignRequest(
                "Altitude Welcome Promo", "altitude_welcome_promo", "en", "WELCOME20"));
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    protected Customer saveCustomer(String mobile, String name, boolean optedIn, boolean blacklist, String tag) {
        Customer c = new Customer();
        c.setTenantId(tenantId);
        c.setMobileE164(mobile);
        c.setName(name);
        c.setEmail(name.toLowerCase(Locale.ROOT) + "@test.whatsflow.ai");
        c.setOptedIn(optedIn);
        c.setBlacklisted(blacklist);
        c.setAttributesJson("{\"tag\":\"" + tag + "\",\"group\":\"CAM\"}");
        if (!optedIn) {
            c.setMarketingEligibility("OPTED_OUT");
        } else if ("Harish".equals(name) || "Amit".equals(name) || "VipUser".equals(name)) {
            c.setMarketingEligibility("ELIGIBLE");
            c.setLastEngagementAt(java.time.Instant.now());
        } else {
            c.setMarketingEligibility("WAITING_FOR_ENGAGEMENT");
        }
        return customers.save(c);
    }

    protected UUID createOtherTenantCustomerConflictPhone() {
        Company other = new Company();
        other.setName("Other Co");
        other.setSlug("other-" + UUID.randomUUID().toString().substring(0, 8));
        other.setStatus("ACTIVE");
        companies.save(other);
        otherTenantId = other.getId();
        Customer foreign = new Customer();
        foreign.setTenantId(otherTenantId);
        foreign.setMobileE164("+917506426501");
        foreign.setName("Foreign Harish");
        foreign.setOptedIn(true);
        customers.save(foreign);
        return otherTenantId;
    }

    protected long outboxCount(String eventType) {
        return outbox.findByTenantIdAndEventTypeAndDeletedFalse(tenantId, eventType).size();
    }

    protected List<Customer> primaryAudience() {
        return List.of(c1, c2, c3);
    }
}
