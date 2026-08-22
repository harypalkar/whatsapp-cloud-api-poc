package com.whatsflow.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * H2 local DB was created with attributes_json VARCHAR(255); campaign tagging needs TEXT/CLOB.
 * Runs before DemoSeedService so new CRM columns exist.
 */
@Component
@Order(1)
@ConditionalOnProperty(name = "spring.datasource.driver-class-name", havingValue = "org.h2.Driver")
public class LocalH2SchemaPatch implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LocalH2SchemaPatch.class);

    private final JdbcTemplate jdbc;

    public LocalH2SchemaPatch(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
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
        try {
            jdbc.execute("""
                    UPDATE conversations
                    SET last_message_at = (
                        SELECT MAX(m.created_date) FROM messages m
                        WHERE m.conversation_id = conversations.id AND (m.deleted = FALSE OR m.deleted IS NULL)
                    )
                    WHERE last_message_at IS NULL
                    """);
            log.info("Backfilled conversations.last_message_at from messages");
        } catch (Exception ex) {
            log.debug("conversations.last_message_at backfill skipped: {}", ex.getMessage());
        }
        try {
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS marketing_eligibility VARCHAR(32) DEFAULT 'WAITING_FOR_ENGAGEMENT'");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS last_engagement_at TIMESTAMP");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS last_marketing_sent_at TIMESTAMP");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS last_marketing_reply_at TIMESTAMP");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS marketing_restriction_count INT DEFAULT 0 NOT NULL");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS last_restricted_at TIMESTAMP");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS last_restricted_reason VARCHAR(500)");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS last_restricted_error_code VARCHAR(32)");
            jdbc.execute("ALTER TABLE customers ADD COLUMN IF NOT EXISTS next_eligibility_check_at TIMESTAMP");
            log.info("Patched customers marketing eligibility columns");
        } catch (Exception ex) {
            log.debug("customers marketing eligibility patch skipped: {}", ex.getMessage());
        }
        try {
            jdbc.execute("""
                    UPDATE messages
                    SET sent_at = created_date
                    WHERE sent_at IS NULL AND created_date IS NOT NULL
                    """);
            log.info("Backfilled messages.sent_at from created_date");
        } catch (Exception ex) {
            log.debug("messages.sent_at backfill skipped: {}", ex.getMessage());
        }
        try {
            jdbc.execute("ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS name_status VARCHAR(64)");
            log.info("Patched whatsapp_accounts.name_status");
        } catch (Exception ex) {
            log.debug("whatsapp_accounts.name_status patch skipped: {}", ex.getMessage());
        }
    }
}
