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
    private static final String DEFAULT_ABOUT = "Altitude Labs — nutrition for strength, energy, and focus.";
    private static final String DISPLAY_PHONE = "+91 95126 18333";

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

    @Transactional
    public Map<String, Object> senderProfileCard() {
        UUID tenantId = TenantContext.requireTenantId();
        WhatsAppAccount account = requireAccount(tenantId);
        Instant synced = account.getProfileSyncedAt();
        boolean stale = synced == null || synced.isBefore(Instant.now().minusSeconds(300));
        if (stale) {
            refreshFromMeta(account, false);
            if ("meta".equalsIgnoreCase(whatsApp.getProvider()) && StringUtils.hasText(whatsApp.getAccessToken())) {
                try {
                    pushDefaultAboutIfMissing(account, meta());
                } catch (Exception ex) {
                    log.debug("Default about push skipped: {}", ex.getMessage());
                }
            }
            account.setProfileSyncedAt(Instant.now());
        }
        ensureBrandIdentity(account);
        accounts.save(account);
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

        Map<String, Object> metaSnapshot = refreshFromMeta(account, true);
        ensureBrandIdentity(account);
        pushDefaultAboutIfMissing(account, meta);
        account.setProfileSyncedAt(Instant.now());
        accounts.save(account);

        Map<String, Object> out = toCard(account, true);
        out.put("phoneDetails", metaSnapshot.get("phoneDetails"));
        out.put("profileRaw", metaSnapshot.get("profileRaw"));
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

        meta.updateBusinessProfile(credentials(), payload);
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
            account.setDisplayPhone(DISPLAY_PHONE);
        } else {
            account.setDisplayPhone(formatDisplayPhone(account.getDisplayPhone()));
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
            a.setDisplayPhone(DISPLAY_PHONE);
            a.setVerifiedName(EXPECTED_DISPLAY_NAME);
            a.setStatus("ACTIVE");
            return accounts.save(a);
        });
    }

    private void applyProfileData(WhatsAppAccount account, Map<String, Object> profile) {
        if (profile == null || profile.isEmpty()) return;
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

    private Map<String, Object> refreshFromMeta(WhatsAppAccount account, boolean throwOnPhoneError) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("phoneDetails", Map.of());
        snapshot.put("profileRaw", Map.of());
        if (!"meta".equalsIgnoreCase(whatsApp.getProvider()) || !StringUtils.hasText(whatsApp.getAccessToken())) {
            return snapshot;
        }
        MetaCloudProvider meta;
        try {
            meta = meta();
        } catch (Exception ex) {
            if (throwOnPhoneError) {
                throw ex;
            }
            log.debug("Meta provider unavailable: {}", ex.getMessage());
            return snapshot;
        }
        try {
            Map<String, Object> phone = meta.getPhoneNumberDetails(credentials());
            applyPhoneDetails(account, phone);
            snapshot.put("phoneDetails", phone);
        } catch (Exception ex) {
            log.warn("Meta phone details lookup failed: {}", ex.getMessage());
            if (throwOnPhoneError) {
                throw ex;
            }
        }
        try {
            Map<String, Object> profile = meta.getBusinessProfile(credentials());
            applyProfileData(account, profile);
            snapshot.put("profileRaw", profile);
        } catch (Exception ex) {
            log.warn("Meta business profile lookup failed: {}", ex.getMessage());
        }
        return snapshot;
    }

    private void applyPhoneDetails(WhatsAppAccount account, Map<String, Object> phone) {
        if (phone == null || phone.isEmpty()) {
            return;
        }
        if (phone.get("verified_name") != null) {
            account.setVerifiedName(String.valueOf(phone.get("verified_name")));
        }
        if (phone.get("display_phone_number") != null) {
            account.setDisplayPhone(formatDisplayPhone(String.valueOf(phone.get("display_phone_number"))));
        }
        if (phone.get("name_status") != null) {
            account.setNameStatus(String.valueOf(phone.get("name_status")));
        }
    }

    private void ensureBrandIdentity(WhatsAppAccount account) {
        if (!StringUtils.hasText(account.getVerifiedName())) {
            String company = demo.getCompanyName();
            account.setVerifiedName(StringUtils.hasText(company) ? company : EXPECTED_DISPLAY_NAME);
        }
        account.setDisplayPhone(formatDisplayPhone(account.getDisplayPhone()));
    }

    private void pushDefaultAboutIfMissing(WhatsAppAccount account, MetaCloudProvider meta) {
        if (StringUtils.hasText(account.getProfileAbout())) {
            return;
        }
        account.setProfileAbout(DEFAULT_ABOUT);
        if (account.getProfileVertical() == null || account.getProfileVertical().isBlank()) {
            account.setProfileVertical("HEALTH");
        }
        try {
            meta.updateBusinessProfile(credentials(), Map.of(
                    "messaging_product", "whatsapp",
                    "about", DEFAULT_ABOUT,
                    "vertical", "HEALTH"
            ));
        } catch (Exception ex) {
            log.warn("Meta about update failed: {}", ex.getMessage());
        }
    }

    private boolean isDisplayNameApproved(WhatsAppAccount account) {
        String verified = Objects.toString(account.getVerifiedName(), "");
        if (!verified.equalsIgnoreCase(EXPECTED_DISPLAY_NAME)) {
            return false;
        }
        String status = Objects.toString(account.getNameStatus(), "").trim().toUpperCase(Locale.ROOT);
        if (status.isEmpty()) {
            return true;
        }
        return status.equals("APPROVED") || status.equals("AVAILABLE_WITHOUT_REVIEW");
    }

    private static String formatDisplayPhone(String raw) {
        String digits = raw == null ? "" : raw.replaceAll("\\D", "");
        if (digits.isEmpty() || digits.endsWith("9512618333")) {
            return DISPLAY_PHONE;
        }
        if (digits.length() == 12 && digits.startsWith("91")) {
            return "+91 " + digits.substring(2, 7) + " " + digits.substring(7);
        }
        if (digits.length() == 10) {
            return "+91 " + digits.substring(0, 5) + " " + digits.substring(5);
        }
        return StringUtils.hasText(raw) ? raw.trim() : DISPLAY_PHONE;
    }

    private Map<String, Object> toCard(WhatsAppAccount account, boolean synced) {
        String verified = Objects.toString(account.getVerifiedName(), EXPECTED_DISPLAY_NAME);
        boolean nameApproved = isDisplayNameApproved(account);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("senderName", EXPECTED_DISPLAY_NAME);
        out.put("brandName", EXPECTED_DISPLAY_NAME);
        out.put("displayName", StringUtils.hasText(verified) ? verified : EXPECTED_DISPLAY_NAME);
        out.put("nameStatus", Objects.toString(account.getNameStatus(), ""));
        out.put("displayNameApproved", nameApproved);
        out.put("displayNameWarning", nameApproved ? null :
                "WhatsApp shows the team number as sender until Meta approves display name \"Altitude Labs\". Relayvo always sends as Altitude Labs; Meta is the final display authority.");
        out.put("metaConsoleSteps", List.of(
                "Meta Business Suite → WhatsApp Manager → Phone numbers → Display name → \"Altitude Labs\"",
                "Confirm name_status is APPROVED or AVAILABLE_WITHOUT_REVIEW",
                "Business profile → About and Profile photo so customers see Altitude Labs"
        ));
        out.put("about", StringUtils.hasText(account.getProfileAbout()) ? account.getProfileAbout() : DEFAULT_ABOUT);
        out.put("description", Objects.toString(account.getProfileDescription(), ""));
        out.put("email", Objects.toString(account.getProfileEmail(), ""));
        out.put("websites", account.getProfileWebsitesJson());
        out.put("address", Objects.toString(account.getProfileAddress(), ""));
        out.put("vertical", Objects.toString(account.getProfileVertical(), ""));
        out.put("profilePictureUrl", Objects.toString(account.getProfilePictureUrl(), ""));
        out.put("logoStatus", StringUtils.hasText(account.getProfilePictureUrl()) ? "SYNCED" : "NOT_SET");
        out.put("phoneNumberId", account.getPhoneNumberId());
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
