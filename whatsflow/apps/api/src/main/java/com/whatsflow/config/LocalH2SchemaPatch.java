package com.whatsflow.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * H2 local DB was created with attributes_json VARCHAR(255); campaign tagging needs TEXT/CLOB.
 */
@Component
@ConditionalOnProperty(name = "spring.datasource.driver-class-name", havingValue = "org.h2.Driver")
public class LocalH2SchemaPatch {

    private static final Logger log = LoggerFactory.getLogger(LocalH2SchemaPatch.class);

    private final JdbcTemplate jdbc;

    public LocalH2SchemaPatch(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void widenCustomerAttributesColumn() {
        try {
            jdbc.execute("ALTER TABLE customers ALTER COLUMN attributes_json SET DATA TYPE CLOB");
            log.info("Patched customers.attributes_json to CLOB");
        } catch (Exception ex) {
            log.debug("customers.attributes_json patch skipped: {}", ex.getMessage());
        }
        try {
            jdbc.execute("ALTER TABLE conversations ADD COLUMN IF NOT EXISTS last_message_at TIMESTAMP");
            log.info("Patched conversations.last_message_at");
        } catch (Exception ex) {
            log.debug("conversations.last_message_at patch skipped: {}", ex.getMessage());
        }
    }
}
