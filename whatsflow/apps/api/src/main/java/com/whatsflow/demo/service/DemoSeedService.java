package com.whatsflow.demo.service;

import com.whatsflow.campaign.domain.Campaign;
import com.whatsflow.campaign.domain.PromoCode;
import com.whatsflow.campaign.repository.CampaignRepository;
import com.whatsflow.campaign.repository.PromoCodeRepository;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.common.crypto.AesGcmEncryptor;
import com.whatsflow.company.domain.Company;
import com.whatsflow.company.repository.CompanyRepository;
import com.whatsflow.conversation.domain.Conversation;
import com.whatsflow.conversation.repository.ConversationRepository;
import com.whatsflow.customer.domain.Customer;
import com.whatsflow.customer.repository.CustomerRepository;
import com.whatsflow.customer.service.MarketingEligibilityService;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.forms.domain.FormDefinition;
import com.whatsflow.forms.repository.FormRepository;
import com.whatsflow.identity.domain.Role;
import com.whatsflow.identity.domain.UserAccount;
import com.whatsflow.identity.repository.RoleRepository;
import com.whatsflow.identity.repository.UserAccountRepository;
import com.whatsflow.message.domain.Message;
import com.whatsflow.message.repository.MessageRepository;
import com.whatsflow.whatsapp.domain.WhatsAppAccount;
import com.whatsflow.whatsapp.repository.WhatsAppAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Seeds a lean Altitude Labs workspace with only real test mobiles (Harish / Amit / Bharat).
 * On every boot, prunes previously seeded dummy customers/campaigns.
 */
@Component
@Order(100)
public class DemoSeedService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoSeedService.class);

    private final DemoProperties demo;
    private final CompanyRepository companies;
    private final UserAccountRepository users;
    private final RoleRepository roles;
    private final CustomerRepository customers;
    private final CampaignRepository campaigns;
    private final PromoCodeRepository promoCodes;
    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final FormRepository forms;
    private final WhatsAppAccountRepository whatsAppAccounts;
    private final PasswordEncoder encoder;
    private final AesGcmEncryptor encryptor;
    private final WhatsAppProperties whatsAppProps;
    private final MarketingEligibilityService eligibility;

    public DemoSeedService(DemoProperties demo, CompanyRepository companies, UserAccountRepository users,
                           RoleRepository roles, CustomerRepository customers, CampaignRepository campaigns,
                           PromoCodeRepository promoCodes,
                           ConversationRepository conversations, MessageRepository messages, FormRepository forms,
                           WhatsAppAccountRepository whatsAppAccounts, PasswordEncoder encoder,
                           AesGcmEncryptor encryptor, WhatsAppProperties whatsAppProps,
                           MarketingEligibilityService eligibility) {
        this.demo = demo;
        this.companies = companies;
        this.users = users;
        this.roles = roles;
        this.customers = customers;
        this.campaigns = campaigns;
        this.promoCodes = promoCodes;
        this.conversations = conversations;
        this.messages = messages;
        this.forms = forms;
        this.whatsAppAccounts = whatsAppAccounts;
        this.encoder = encoder;
        this.encryptor = encryptor;
        this.whatsAppProps = whatsAppProps;
        this.eligibility = eligibility;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!demo.isEnabled()) {
            return;
        }
        var existing = users.findByEmailIgnoreCaseAndDeletedFalse(demo.getEmail());
        if (existing.isPresent()) {
            UUID tenantId = existing.get().getTenantId();
            log.info("Demo workspace already seeded for {} — pruning to real audience only", demo.getEmail());
            pruneToRealAudience(tenantId);
            ensureRealCustomers(tenantId);
            return;
        }
        log.info("Seeding WhatsFlow demo workspace (real audience only): {} / {}", demo.getCompanyName(), demo.getEmail());
        seedFresh();
    }

    private Set<String> allowedMobiles() {
        Set<String> allowed = new LinkedHashSet<>();
        allowed.add(demo.resolveCustomer1());
        if (demo.resolveCustomer2() != null) {
            allowed.add(demo.resolveCustomer2());
        }
        if (demo.resolveCustomer3() != null) {
            allowed.add(demo.resolveCustomer3());
        }
        return allowed;
    }

    private void pruneToRealAudience(UUID tenantId) {
        Set<String> allowed = allowedMobiles();
        List<Customer> all = customers.findByTenantIdAndDeletedFalse(tenantId, PageRequest.of(0, 5000)).getContent();
        int removed = 0;
        for (Customer c : all) {
            String digits = c.getMobileE164() == null ? "" : c.getMobileE164().replaceAll("\\D", "");
            if (!allowed.contains(digits)) {
                c.setDeleted(true);
                customers.save(c);
                removed++;
            }
        }
        List<Campaign> camps = campaigns.findByTenantIdAndDeletedFalse(tenantId, PageRequest.of(0, 500)).getContent();
        int campRemoved = 0;
        for (Campaign camp : camps) {
            String n = camp.getName() == null ? "" : camp.getName().toLowerCase(Locale.ROOT);
            boolean keep = n.contains("altitude") || n.contains("higher level") || n.contains("harish")
                    || n.contains("welcome promo");
            if (!keep) {
                camp.setDeleted(true);
                campaigns.save(camp);
                campRemoved++;
            }
        }
        log.info("Pruned dummy audience: customersRemoved={}, campaignsRemoved={}, keptMobiles={}",
                removed, campRemoved, allowed);
        pruneOrphanConversations(tenantId, allowed);
    }

    private void pruneOrphanConversations(UUID tenantId, Set<String> allowed) {
        List<Conversation> convs = conversations
                .findByTenantIdAndDeletedFalseOrderByLastMessageAtDescModifiedDateDesc(
                        tenantId, PageRequest.of(0, 5000))
                .getContent();
        int removed = 0;
        for (Conversation conv : convs) {
            Customer owner = customers.findById(conv.getCustomerId()).orElse(null);
            String digits = owner == null || owner.getMobileE164() == null
                    ? ""
                    : owner.getMobileE164().replaceAll("\\D", "");
            boolean keep = owner != null && !owner.isDeleted() && allowed.stream().anyMatch(a -> {
                String tail = a.length() >= 10 ? a.substring(a.length() - 10) : a;
                return a.equals(digits) || digits.endsWith(tail);
            });
            if (!keep) {
                conv.setDeleted(true);
                conversations.save(conv);
                removed++;
            }
        }
        if (removed > 0) {
            log.info("Pruned dummy inbox threads: conversationsRemoved={}", removed);
        }
    }

    private void ensureRealCustomers(UUID tenantId) {
        bootstrapEligibility(upsertReal(tenantId, demo.resolveCustomer1(), "Harish", "harish@demo.whatsflow.ai"));
        if (demo.resolveCustomer2() != null) {
            bootstrapEligibility(upsertReal(tenantId, demo.resolveCustomer2(), "Amit", "amit@demo.whatsflow.ai"));
        }
        if (demo.resolveCustomer3() != null) {
            bootstrapEligibility(upsertReal(tenantId, demo.resolveCustomer3(), "Bharat", "bharat@demo.whatsflow.ai"));
        }
    }

    private void bootstrapEligibility(Customer customer) {
        try {
            eligibility.bootstrapFromMessages(customer);
        } catch (Exception ex) {
            log.warn("Eligibility bootstrap skipped for {}: {}", customer.getName(), ex.getMessage());
        }
    }

    private Customer upsertReal(UUID tenantId, String digits, String name, String email) {
        String e164 = digits.startsWith("+") ? digits : "+" + digits;
        return customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, e164)
                .or(() -> customers.findByTenantIdAndMobileE164AndDeletedFalse(tenantId, digits))
                .map(c -> {
                    if (!name.equals(c.getName())) {
                        c.setName(name);
                        customers.save(c);
                    }
                    return c;
                })
                .orElseGet(() -> {
                    Customer c = new Customer();
                    c.setTenantId(tenantId);
                    c.setName(name);
                    c.setEmail(email);
                    c.setMobileE164(e164);
                    c.setOptedIn(true);
                    c.setBlacklisted(false);
                    c.setAttributesJson("{\"tag\":\"REAL\",\"group\":\"Altitude\"}");
                    return customers.save(c);
                });
    }

    private void seedFresh() {
        Company company = new Company();
        company.setName(demo.getCompanyName());
        company.setSlug(demo.getCompanyName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-") + "-demo");
        company.setStatus("ACTIVE");
        company.setTimezone("Asia/Kolkata");
        company.setGstin("27AABCU9603R1ZM");
        company.setAddressLine1("Altitude Labs HQ");
        company.setCity("Mumbai");
        company.setState("Maharashtra");
        company.setPincode("400001");
        company.setPlanCode("PROFESSIONAL");
        company.setOnboardingStep(5);
        company.setOnboardingCompleted(true);
        company.setWhatsappConnected(true);
        companies.save(company);
        UUID tenantId = company.getId();

        Role admin = new Role();
        admin.setTenantId(tenantId);
        admin.setCode("COMPANY_ADMIN");
        admin.setName("Company Admin");
        roles.save(admin);

        UserAccount user = new UserAccount();
        user.setTenantId(tenantId);
        user.setEmail(demo.getEmail().toLowerCase(Locale.ROOT));
        user.setPasswordHash(encoder.encode(demo.getPassword()));
        user.setFullName(demo.getFullName());
        user.setEmailVerified(true);
        user.setEnabled(true);
        users.save(user);

        WhatsAppAccount wa = new WhatsAppAccount();
        wa.setTenantId(tenantId);
        wa.setPhoneNumberId(StringUtils.hasText(whatsAppProps.getPhoneNumberId())
                ? whatsAppProps.getPhoneNumberId() : "1226308087231072");
        wa.setWabaId(StringUtils.hasText(whatsAppProps.getBusinessAccountId())
                ? whatsAppProps.getBusinessAccountId() : "1583394760167591");
        wa.setBusinessId("altitude-business");
        wa.setDisplayPhone("+91 95126 18333");
        wa.setVerifiedName(demo.getCompanyName());
        wa.setAccessTokenEnc(encryptor.encrypt("demo-access-token"));
        wa.setWebhookVerifyToken("whatsflow-demo-verify");
        wa.setStatus("CONNECTED");
        whatsAppAccounts.save(wa);

        List<Customer> real = new ArrayList<>();
        real.add(upsertReal(tenantId, demo.resolveCustomer1(), "Harish", "harish@demo.whatsflow.ai"));
        if (demo.resolveCustomer2() != null) {
            real.add(upsertReal(tenantId, demo.resolveCustomer2(), "Amit", "amit@demo.whatsflow.ai"));
        }
        if (demo.resolveCustomer3() != null) {
            real.add(upsertReal(tenantId, demo.resolveCustomer3(), "Bharat", "bharat@demo.whatsflow.ai"));
        }

        Campaign welcome = new Campaign();
        welcome.setTenantId(tenantId);
        welcome.setName(demo.getCampaignName());
        welcome.setStatus("DRAFT");
        welcome.setTemplateName(demo.getTemplateName());
        welcome.setLanguage("en");
        welcome.setPromoCode(demo.getPromoCode());
        welcome.setWhatsappAccountId(wa.getId());
        welcome.setDescription("Altitude Labs real-audience campaign");
        campaigns.save(welcome);

        PromoCode promo = new PromoCode();
        promo.setTenantId(tenantId);
        promo.setCampaignId(welcome.getId());
        promo.setCode(demo.getPromoCode());
        promo.setDescription("Altitude Labs welcome promo");
        promo.setDiscountType("PERCENT");
        promo.setDiscountValue(20.0);
        promo.setStatus("ACTIVE");
        promoCodes.save(promo);

        for (int i = 0; i < real.size(); i++) {
            Customer c = real.get(i);
            Conversation conv = new Conversation();
            conv.setTenantId(tenantId);
            conv.setCustomerId(c.getId());
            conv.setAssignedUserId(user.getId());
            conv.setStatus("OPEN");
            conv.setUnreadCount(0);
            conv.setLastMessagePreview("Ready for Altitude Higher Level flow");
            conv.setLastMessageAt(Instant.now().minus(i, ChronoUnit.MINUTES));
            conv.setLastCustomerMessageAt(Instant.now().minus(i, ChronoUnit.HOURS));
            conv.setWindowExpiresAt(Instant.now().plus(20, ChronoUnit.HOURS));
            conversations.save(conv);

            Message outbound = new Message();
            outbound.setTenantId(tenantId);
            outbound.setConversationId(conv.getId());
            outbound.setCustomerId(c.getId());
            outbound.setDirection("OUT");
            outbound.setType("text");
            outbound.setBody("Welcome " + c.getName() + " — Altitude Labs is ready.");
            outbound.setDeliveryStatus("SENT");
            outbound.setSentAt(Instant.now());
            outbound.setWaMessageId("wamid.seed." + i);
            messages.save(outbound);
        }

        FormDefinition form = new FormDefinition();
        form.setTenantId(tenantId);
        form.setName("Altitude Lead Form");
        form.setFormType("LEAD");
        form.setPublicToken("altitude-lead-form");
        form.setStatus("PUBLISHED");
        form.setSchemaJson("{\"fields\":[\"name\",\"mobile\",\"interest\"]}");
        forms.save(form);

        log.info("Demo seed complete: tenant={}, realCustomers={}, campaigns=1", tenantId, real.size());
        real.forEach(this::bootstrapEligibility);
    }
}
