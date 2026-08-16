package com.whatsflow.whatsapp.spi;


import java.util.List;
import java.util.Map;

public interface WhatsAppProvider {
    String id();
    Map<String, Object> sendText(String phoneNumberId, String accessToken, String to, String body);
    Map<String, Object> sendTemplate(String phoneNumberId, String accessToken, String to,
                                     String templateName, String language, List<String> bodyParams);
    Map<String, Object> sendMedia(String phoneNumberId, String accessToken, String to, String type, String link, String caption);

    /** Interactive reply buttons (max 3). Each button: id + title. */
    default Map<String, Object> sendInteractiveButtons(String phoneNumberId, String accessToken, String to,
                                                       String bodyText, List<Map<String, String>> buttons) {
        return sendText(phoneNumberId, accessToken, to, bodyText);
    }

    /** Interactive list (4–10 options). Each row: id + title + optional description. */
    default Map<String, Object> sendInteractiveList(String phoneNumberId, String accessToken, String to,
                                                    String bodyText, String buttonLabel,
                                                    List<Map<String, String>> rows) {
        return sendInteractiveButtons(phoneNumberId, accessToken, to, bodyText, rows == null ? List.of() : rows.stream().limit(3).toList());
    }
}
