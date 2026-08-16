package com.whatsflow.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Local H2 file DBs often keep VARCHAR(255) even when entities use TEXT.
 * Flyway is disabled on the local profile, so patch critical JSON columns at boot.
 */
@Component
@Profile("local")
@Order(1)
public class LocalSchemaPatcher implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(LocalSchemaPatcher.class);
    private final JdbcTemplate jdbc;

    public LocalSchemaPatcher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        alterToClob("campaigns", "tracking_params_json");
        alterToClob("campaign_audiences", "filter_json");
        alterToClob("messages", "meta_errors_json");
        addColumnIfMissing("campaign_states", "selected_at", "TIMESTAMP");
        addColumnIfMissing("whatsapp_accounts", "profile_about", "VARCHAR(512)");
        addColumnIfMissing("whatsapp_accounts", "profile_description", "VARCHAR(1000)");
        addColumnIfMissing("whatsapp_accounts", "profile_email", "VARCHAR(255)");
        addColumnIfMissing("whatsapp_accounts", "profile_websites_json", "CLOB");
        addColumnIfMissing("whatsapp_accounts", "profile_address", "VARCHAR(512)");
        addColumnIfMissing("whatsapp_accounts", "profile_vertical", "VARCHAR(64)");
        addColumnIfMissing("whatsapp_accounts", "profile_picture_url", "VARCHAR(1024)");
        addColumnIfMissing("whatsapp_accounts", "profile_synced_at", "TIMESTAMP");
    }

    private void addColumnIfMissing(String table, String column, String sqlType) {
        try {
            jdbc.execute("ALTER TABLE " + table + " ADD COLUMN IF NOT EXISTS " + column + " " + sqlType);
            log.info("Local schema patch: {}.{} added", table, column);
        } catch (Exception e) {
            try {
                jdbc.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + sqlType);
            } catch (Exception ignored) {
                log.warn("Local schema patch skipped for {}.{}: {}", table, column, e.getMessage());
            }
        }
    }

    private void alterToClob(String table, String column) {
        try {
            jdbc.execute("ALTER TABLE " + table + " ALTER COLUMN " + column + " SET DATA TYPE CLOB");
            log.info("Local schema patch: {}.{} -> CLOB", table, column);
        } catch (Exception e) {
            log.warn("Local schema patch skipped for {}.{}: {}", table, column, e.getMessage());
        }
    }
}
