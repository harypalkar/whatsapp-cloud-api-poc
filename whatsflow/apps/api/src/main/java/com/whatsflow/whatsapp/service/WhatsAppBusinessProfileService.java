package com.whatsflow.whatsapp.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.demo.config.DemoProperties;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.tenant.TenantContext;
import com.whatsflow.whatsapp.domain.WhatsAppAccount;
import org.springframework.beans.factory.ObjectProvider;
import com.whatsflow.whatsapp.provider.MetaCloudProvider;
import com.whatsflow.whatsapp.repository.WhatsAppAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.*;

@Service
public class WhatsAppBusinessProfileService {
    private static final Logger log = LoggerFactory.getLogger(WhatsAppBusinessProfileService.class);
    private static final String EXPECTED_DISPLAY_NAME = "Altitude Labs";

    private final WhatsAppAccountRepository accounts;
    private final ObjectProvider<MetaCloudProvider> metaProvider;
    private final WhatsAppProperties whatsApp;
    private final DemoProperties demo;
    private final ObjectMapper mapper;

    public WhatsAppBusinessProfileService(WhatsAppAccountRepository accounts,
                                          ObjectProvider<MetaCloudProvider> metaProvider,
                                          WhatsAppProperties whatsApp, DemoProperties demo, ObjectMapper mapper) {
        this.accounts = accounts;
        this.metaProvider = metaProvider;
        this.whatsApp = whatsApp;
        this.demo = demo;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> senderProfileCard() {
        UUID tenantId = TenantContext.requireTenantId();
        WhatsAppAccount account = requireAccount(tenantId);
        if ("meta".equalsIgnoreCase(whatsApp.getProvider()) && StringUtils.hasText(whatsApp.getAccessToken())) {
            try {
                MetaCloudProvider meta = meta();
                Map<String, Object> phone = meta.getPhoneNumberDetails(credentials());
                if (phone.get("verified_name") != null) {
                    account.setVerifiedName(String.valueOf(phone.get("verified_name")));
                }
                if (phone.get("display_phone_number") != null) {
                    account.setDisplayPhone(String.valueOf(phone.get("display_phone_number")));
                }
            } catch (Exception ex) {
                log.debug("Live profile name lookup failed: {}", ex.getMessage());
            }
        }
        if (!StringUtils.hasText(account.getVerifiedName())) {
            account.setVerifiedName(demo.getCompanyName());
        }
        return toCard(account, false);
    }

    private MetaCloudProvider meta() {
        MetaCloudProvider m = metaProvider.getIfAvailable();
        if (m == null) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Meta provider not active — set WHATSFLOW_WHATSAPP_PROVIDER=meta");
        }
        return m;
    }

    @Transactional
    public Map<String, Object> syncFromMeta() {
        requireMetaConfigured();
        MetaCloudProvider meta = meta();
        UUID tenantId = TenantContext.requireTenantId();
        WhatsAppAccount account = requireAccount(tenantId);
        syncAccountFromEnv(account);

        Map<String, Object> phone = Map.of();
        try {
            phone = meta.getPhoneNumberDetails(credentials());
            if (phone.get("verified_name") != null) {
                account.setVerifiedName(String.valueOf(phone.get("verified_name")));
            }
            if (phone.get("display_phone_number") != null) {
                account.setDisplayPhone(String.valueOf(phone.get("display_phone_number")));
            }
        } catch (Exception ex) {
            log.warn("Meta phone details sync failed: {}", ex.getMessage());
        }

        Map<String, Object> profile = Map.of();
        try {
            profile = meta.getBusinessProfile(credentials());
            applyProfileData(account, profile);
        } catch (Exception ex) {
            log.warn("Meta business profile sync failed: {}", ex.getMessage());
        }
        account.setProfileSyncedAt(Instant.now());
        accounts.save(account);

        Map<String, Object> out = toCard(account, true);
        out.put("phoneDetails", phone);
        out.put("profileRaw", profile);
        return out;
    }

    @Transactional
    public Map<String, Object> updateOnMeta(Map<String, String> body) {
        requireMetaConfigured();
        MetaCloudProvider meta = meta();
        UUID tenantId = TenantContext.requireTenantId();
        WhatsAppAccount account = requireAccount(tenantId);
        syncAccountFromEnv(account);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("messaging_product", "whatsapp");
        putIfPresent(payload, "about", body, "about", account.getProfileAbout());
        putIfPresent(payload, "description", body, "description", account.getProfileDescription());
        putIfPresent(payload, "email", body, "email", account.getProfileEmail());
        putIfPresent(payload, "address", body, "address", account.getProfileAddress());
        putIfPresent(payload, "vertical", body, "vertical", account.getProfileVertical());
        if (body != null && StringUtils.hasText(body.get("websites"))) {
            payload.put("websites", List.of(body.get("websites").split(",")));
        }
        if (body != null && StringUtils.hasText(body.get("profilePictureHandle"))) {
            payload.put("profile_picture_handle", body.get("profilePictureHandle").trim());
        }

        Map<String, Object> result = meta.updateBusinessProfile(credentials(), payload);
        return syncFromMeta();
    }

    @Transactional
    public void syncAccountFromEnv(WhatsAppAccount account) {
        if (StringUtils.hasText(whatsApp.getPhoneNumberId())) {
            account.setPhoneNumberId(whatsApp.getPhoneNumberId());
        }
        if (StringUtils.hasText(whatsApp.getBusinessAccountId())) {
            account.setWabaId(whatsApp.getBusinessAccountId());
        }
        if (!StringUtils.hasText(account.getDisplayPhone())) {
            account.setDisplayPhone("+91 9512618333");
        }
        accounts.save(account);
    }

    public void assertMetaReadyToSend() {
        requireMetaConfigured();
        if (!"meta".equalsIgnoreCase(whatsApp.getProvider())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "WHATSFLOW_WHATSAPP_PROVIDER must be meta for real sends");
        }
    }

    private void requireMetaConfigured() {
        if (!"meta".equalsIgnoreCase(whatsApp.getProvider())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "Meta provider not active — set WHATSFLOW_WHATSAPP_PROVIDER=meta");
        }
        if (!StringUtils.hasText(whatsApp.getAccessToken())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "WHATSAPP_TOKEN (or WHATSAPP_ACCESS_TOKEN) is not set");
        }
        if (!StringUtils.hasText(whatsApp.getPhoneNumberId())) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE,
                    "WHATSAPP_PHONE_NUMBER_ID is not set");
        }
    }

    private MetaCloudProvider.Credentials credentials() {
        return new MetaCloudProvider.Credentials(whatsApp.getPhoneNumberId(), whatsApp.getAccessToken());
    }

    private WhatsAppAccount requireAccount(UUID tenantId) {
        return accounts.findByTenantIdAndDeletedFalse(tenantId).orElseGet(() -> {
            WhatsAppAccount a = new WhatsAppAccount();
            a.setTenantId(tenantId);
            a.setPhoneNumberId(StringUtils.hasText(whatsApp.getPhoneNumberId()) ? whatsApp.getPhoneNumberId() : "unset");
            a.setDisplayPhone("+91 9512618333");
            a.setVerifiedName(demo.getCompanyName());
            a.setStatus("ACTIVE");
            return accounts.save(a);
        });
    }

    private void applyProfileData(WhatsAppAccount account, Map<String, Object> profile) {
        Object dataObj = profile.get("data");
        if (!(dataObj instanceof List<?> list) || list.isEmpty()) return;
        if (!(list.get(0) instanceof Map<?, ?> row)) return;
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) row;
        if (data.get("about") != null) account.setProfileAbout(String.valueOf(data.get("about")));
        if (data.get("description") != null) account.setProfileDescription(String.valueOf(data.get("description")));
        if (data.get("email") != null) account.setProfileEmail(String.valueOf(data.get("email")));
        if (data.get("address") != null) account.setProfileAddress(String.valueOf(data.get("address")));
        if (data.get("vertical") != null) account.setProfileVertical(String.valueOf(data.get("vertical")));
        if (data.get("profile_picture_url") != null) {
            account.setProfilePictureUrl(String.valueOf(data.get("profile_picture_url")));
        }
        if (data.get("websites") instanceof List<?> sites) {
            try {
                account.setProfileWebsitesJson(mapper.writeValueAsString(sites));
            } catch (Exception ignored) {
                account.setProfileWebsitesJson(sites.toString());
            }
        }
    }

    private Map<String, Object> toCard(WhatsAppAccount account, boolean synced) {
        String verified = Objects.toString(account.getVerifiedName(), "");
        boolean nameApproved = verified.equalsIgnoreCase(EXPECTED_DISPLAY_NAME);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("brandName", EXPECTED_DISPLAY_NAME);
        out.put("displayName", verified);
        out.put("displayNameApproved", nameApproved);
        out.put("displayNameWarning", nameApproved ? null :
                "WhatsApp shows the phone number until Meta approves display name \"Altitude Labs\" in Business Manager → WhatsApp Manager → Phone numbers → Display name.");
        out.put("metaConsoleSteps", List.of(
                "Meta Business Suite → Settings → WhatsApp accounts → select your number",
                "Business profile → Display name → set to \"Altitude Labs\" and submit for review",
                "Upload logo under Business profile → Profile photo",
                "Wait for Meta approval (can take 24–72 hours)"
        ));
        out.put("about", Objects.toString(account.getProfileAbout(), ""));
        out.put("description", Objects.toString(account.getProfileDescription(), ""));
        out.put("email", Objects.toString(account.getProfileEmail(), ""));
        out.put("websites", account.getProfileWebsitesJson());
        out.put("address", Objects.toString(account.getProfileAddress(), ""));
        out.put("vertical", Objects.toString(account.getProfileVertical(), ""));
        out.put("profilePictureUrl", Objects.toString(account.getProfilePictureUrl(), ""));
        out.put("logoStatus", StringUtils.hasText(account.getProfilePictureUrl()) ? "SYNCED" : "NOT_SET");
        out.put("phoneNumberId", account.getPhoneNumberId());
        out.put("phoneNumber", Objects.toString(account.getDisplayPhone(), "+91 9512618333"));
        out.put("provider", whatsApp.getProvider());
        out.put("profileSyncedAt", account.getProfileSyncedAt());
        out.put("synced", synced);
        return out;
    }

    private static void putIfPresent(Map<String, Object> payload, String key, Map<String, String> body,
                                       String bodyKey, String fallback) {
        String val = body != null && StringUtils.hasText(body.get(bodyKey)) ? body.get(bodyKey) : fallback;
        if (StringUtils.hasText(val)) payload.put(key, val);
    }
}
