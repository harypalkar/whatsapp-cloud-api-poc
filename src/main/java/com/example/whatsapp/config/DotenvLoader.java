package com.example.whatsapp.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Loads key=value pairs from a project-root {@code .env} file.
 * Also maps WHATSAPP_* keys onto {@code whatsapp.*} so Cloud API credentials bind
 * even if placeholder interpolation already ran.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DotenvLoader implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Path envFile = resolveEnvFile();
        if (envFile == null) {
            return;
        }

        Map<String, Object> values = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(envFile)) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.contains("=")) {
                    continue;
                }
                int idx = trimmed.indexOf('=');
                String key = trimmed.substring(0, idx).trim();
                String value = unquote(trimmed.substring(idx + 1).trim());
                if (key.isEmpty() || !StringUtils.hasText(value)) {
                    continue;
                }
                if (isPlaceholder(value)) {
                    continue;
                }
                if (!alreadySet(environment, key)) {
                    values.put(key, value);
                }
                putMapped(values, environment, key, value);
            }
        } catch (IOException ignored) {
            return;
        }

        if (!values.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource("dotenv", values));
        }
    }

    private static void putMapped(
            Map<String, Object> values, ConfigurableEnvironment environment, String key, String value) {
        switch (key) {
            case "WHATSAPP_TOKEN", "WHATSAPP_ACCESS_TOKEN" -> {
                putIfUnset(values, environment, "whatsapp.access-token", value);
                putIfUnset(values, environment, "whatsapp.token", value);
                putIfUnset(values, environment, "WHATSAPP_TOKEN", value);
            }
            case "WHATSAPP_PHONE_NUMBER_ID" -> {
                putIfUnset(values, environment, "whatsapp.phone-number-id", value);
                putIfUnset(values, environment, "WHATSAPP_PHONE_NUMBER_ID", value);
            }
            case "WHATSAPP_BUSINESS_ACCOUNT_ID" ->
                    putIfUnset(values, environment, "whatsapp.business-account-id", value);
            case "WHATSAPP_DISPLAY_PHONE" ->
                    putIfUnset(values, environment, "whatsapp.display-phone-number", value);
            case "WHATSAPP_DISPLAY_NAME" ->
                    putIfUnset(values, environment, "whatsapp.display-name", value);
            case "WHATSAPP_VERIFY_TOKEN" -> {
                putIfUnset(values, environment, "whatsapp.verify-token", value);
                putIfUnset(values, environment, "whatsapp.webhook.verify-token", value);
            }
            case "WHATSAPP_API_VERSION" ->
                    putIfUnset(values, environment, "whatsapp.api-version", value);
            case "WHATSAPP_TEMPLATE_NAME" ->
                    putIfUnset(values, environment, "whatsapp.template-name", value);
            case "WHATSAPP_TEMPLATE_LANGUAGE" ->
                    putIfUnset(values, environment, "whatsapp.template-language", value);
            case "WHATSAPP_TEMPLATE_ID" ->
                    putIfUnset(values, environment, "whatsapp.template-id", value);
            case "WHATSAPP_TEMPLATE_BODY_PARAM_COUNT" ->
                    putIfUnset(values, environment, "whatsapp.template-body-param-count", value);
            case "WHATSAPP_AUTO_REPLY_MESSAGE" ->
                    putIfUnset(values, environment, "whatsapp.auto-reply-message", value);
            default -> {
            }
        }
    }

    private static void putIfUnset(
            Map<String, Object> values, ConfigurableEnvironment environment, String key, String value) {
        if (!alreadySet(environment, key)) {
            values.put(key, value);
        }
    }

    private static boolean alreadySet(ConfigurableEnvironment environment, String key) {
        if (StringUtils.hasText(System.getenv(key))) {
            return true;
        }
        return StringUtils.hasText(environment.getProperty(key));
    }

    private static boolean isPlaceholder(String value) {
        String v = value.toLowerCase();
        return v.contains("your-permanent") || v.contains("your-phone-number") || v.contains("your-waba")
                || v.equals("changeme") || v.equals("xxx");
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private Path resolveEnvFile() {
        Path[] candidates = new Path[] {
                Path.of(".env"),
                Path.of(System.getProperty("user.dir", "."), ".env"),
                Path.of(System.getProperty("user.dir", "."), "..", ".env").normalize()
        };
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        return null;
    }
}
