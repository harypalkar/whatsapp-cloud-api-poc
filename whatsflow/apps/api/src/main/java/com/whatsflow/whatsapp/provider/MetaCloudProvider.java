package com.whatsflow.whatsapp.provider;


import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whatsflow.config.WhatsAppProperties;
import com.whatsflow.exception.BusinessException;
import com.whatsflow.exception.ErrorCode;
import com.whatsflow.whatsapp.spi.WhatsAppProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.*;

@Component
@ConditionalOnProperty(name = "whatsapp.provider", havingValue = "meta")
public class MetaCloudProvider implements WhatsAppProvider {
    private static final Logger log = LoggerFactory.getLogger(MetaCloudProvider.class);

    public record Credentials(String phoneNumberId, String accessToken) {}

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final WhatsAppProperties props;
    private final RestClient client;
    private final ObjectMapper mapper;

    public MetaCloudProvider(WhatsAppProperties props, RestClient.Builder builder, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
        String version = props.getApiVersion() == null ? "v23.0" : props.getApiVersion().trim();
        this.client = builder.clone()
                .baseUrl(props.getGraphBaseUrl() + "/" + version + "/")
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Override public String id() { return "meta"; }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> sendText(String phoneNumberId, String accessToken, String to, String body) {
        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", normalizeTo(to),
                "type", "text",
                "text", Map.of("body", body)
        );
        return postMessages(phoneNumberId, accessToken, payload);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> sendTemplate(String phoneNumberId, String accessToken, String to,
                                            String templateName, String language, List<String> bodyParams) {
        List<Map<String, Object>> params = bodyParams == null ? List.of() :
                bodyParams.stream().map(p -> Map.<String, Object>of("type", "text", "text", p)).toList();
        Map<String, Object> template = new HashMap<>();
        template.put("name", templateName);
        template.put("language", Map.of("code", language));
        if (!params.isEmpty()) {
            template.put("components", List.of(Map.of("type", "body", "parameters", params)));
        }
        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", normalizeTo(to),
                "type", "template",
                "template", template
        );
        return postMessages(phoneNumberId, accessToken, payload);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> sendMedia(String phoneNumberId, String accessToken, String to, String type, String link, String caption) {
        Map<String, Object> media = new HashMap<>();
        media.put("link", link);
        if (caption != null) media.put("caption", caption);
        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", normalizeTo(to),
                "type", type,
                type, media
        );
        return postMessages(phoneNumberId, accessToken, payload);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> sendInteractiveButtons(String phoneNumberId, String accessToken, String to,
                                                      String bodyText, List<Map<String, String>> buttons) {
        List<Map<String, Object>> rows = buttons == null ? List.of() : buttons.stream().limit(3).map(b -> Map.<String, Object>of(
                "type", "reply",
                "reply", Map.of(
                        "id", b.getOrDefault("id", "opt"),
                        "title", truncate(b.getOrDefault("title", "Option"), 20)
                )
        )).toList();
        Map<String, Object> interactive = Map.of(
                "type", "button",
                "body", Map.of("text", bodyText == null ? "" : bodyText),
                "action", Map.of("buttons", rows)
        );
        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", normalizeTo(to),
                "type", "interactive",
                "interactive", interactive
        );
        return postMessages(phoneNumberId, accessToken, payload);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Object> sendInteractiveList(String phoneNumberId, String accessToken, String to,
                                                   String bodyText, String buttonLabel,
                                                   List<Map<String, String>> rows) {
        List<Map<String, Object>> listRows = rows == null ? List.of() : rows.stream().limit(10).map(r -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.getOrDefault("id", "opt"));
            row.put("title", truncate(r.getOrDefault("title", "Option"), 24));
            if (r.containsKey("description")) {
                row.put("description", truncate(r.getOrDefault("description", ""), 72));
            }
            return row;
        }).toList();
        Map<String, Object> interactive = Map.of(
                "type", "list",
                "body", Map.of("text", bodyText == null ? "" : bodyText),
                "action", Map.of(
                        "button", truncate(buttonLabel == null ? "Options" : buttonLabel, 20),
                        "sections", List.of(Map.of("title", "Options", "rows", listRows))
                )
        );
        Map<String, Object> payload = Map.of(
                "messaging_product", "whatsapp",
                "to", normalizeTo(to),
                "type", "interactive",
                "interactive", interactive
        );
        return postMessages(phoneNumberId, accessToken, payload);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getBusinessProfile(Credentials creds) {
        String fields = "about,address,description,email,profile_picture_url,websites,vertical";
        return get(creds, creds.phoneNumberId() + "/whatsapp_business_profile?fields=" + fields);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> updateBusinessProfile(Credentials creds, Map<String, Object> body) {
        return postJson(creds, creds.phoneNumberId() + "/whatsapp_business_profile", body);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getPhoneNumberDetails(Credentials creds) {
        return get(creds, creds.phoneNumberId()
                + "?fields=verified_name,display_phone_number,quality_rating,name_status,code_verification_status,status");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> listMessageTemplates(Credentials creds, String wabaId) {
        return get(creds, wabaId + "/message_templates?fields=name,status,category,language,components&limit=80");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> postMessages(String phoneNumberId, String accessToken, Map<String, Object> payload) {
        log.info("Meta send to={} type={}", payload.get("to"), payload.get("type"));
        return postJson(new Credentials(phoneNumberId, accessToken), phoneNumberId + "/messages", payload);
    }

    private Map<String, Object> get(Credentials creds, String path) {
        try {
            String raw = client.get().uri(uriPath(path))
                    .header("Authorization", "Bearer " + creds.accessToken())
                    .retrieve()
                    .body(String.class);
            return readMap(raw);
        } catch (RestClientResponseException ex) {
            throw metaError("GET " + path, ex);
        }
    }

    private Map<String, Object> postJson(Credentials creds, String path, Map<String, Object> payload) {
        try {
            String raw = client.post().uri(uriPath(path))
                    .header("Authorization", "Bearer " + creds.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
            return readMap(raw);
        } catch (RestClientResponseException ex) {
            throw metaError("POST " + path, ex);
        }
    }

    private Map<String, Object> readMap(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            return mapper.readValue(raw, MAP_TYPE);
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BUSINESS_RULE, "Meta API parse error: " + summarize(raw));
        }
    }

    private BusinessException metaError(String action, RestClientResponseException ex) {
        String body = ex.getResponseBodyAsString();
        log.error("Meta API {} failed status={} body={}", action, ex.getStatusCode().value(), body);
        return new BusinessException(ErrorCode.BUSINESS_RULE,
                "Meta API error (" + ex.getStatusCode().value() + "): " + summarize(body));
    }

    private static String summarize(String body) {
        if (body == null || body.isBlank()) return "unknown error";
        return body.length() > 400 ? body.substring(0, 400) + "…" : body;
    }

    private static String uriPath(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        return path.startsWith("/") ? path : "/" + path;
    }

    private static String normalizeTo(String to) {
        if (to == null) return "";
        return to.replace("+", "").replaceAll("[^0-9]", "");
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
