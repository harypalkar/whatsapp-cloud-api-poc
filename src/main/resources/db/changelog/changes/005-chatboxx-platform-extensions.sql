--liquibase formatted sql

--changeset relevo:005-chatboxx-platform-extensions

ALTER TABLE customers ADD COLUMN email VARCHAR(255);
ALTER TABLE customers ADD COLUMN country VARCHAR(64);
ALTER TABLE customers ADD COLUMN tags VARCHAR(512);
ALTER TABLE customers ADD COLUMN marketing_eligibility VARCHAR(40) NOT NULL DEFAULT 'WAITING_FOR_ENGAGEMENT';
ALTER TABLE customers ADD COLUMN marketing_opt_in BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE customers ADD COLUMN marketing_opt_in_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN marketing_opt_in_source VARCHAR(128);
ALTER TABLE customers ADD COLUMN marketing_opt_out_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN last_inbound_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN last_outbound_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN last_marketing_sent_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN last_marketing_delivered_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN last_marketing_failed_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN last_marketing_error_code VARCHAR(32);
ALTER TABLE customers ADD COLUMN last_delivery_status VARCHAR(50);
ALTER TABLE customers ADD COLUMN last_restricted_at TIMESTAMP;
ALTER TABLE customers ADD COLUMN last_restricted_reason VARCHAR(512);

CREATE INDEX IF NOT EXISTS idx_customers_company ON customers (company_id);
CREATE INDEX IF NOT EXISTS idx_customers_mobile ON customers (mobile);
CREATE INDEX IF NOT EXISTS idx_customers_eligibility ON customers (marketing_eligibility);
CREATE INDEX IF NOT EXISTS idx_customers_company_mobile ON customers (company_id, mobile);

CREATE TABLE IF NOT EXISTS customer_consent (
    id                 BIGSERIAL PRIMARY KEY,
    company_id         BIGINT,
    customer_id        BIGINT NOT NULL,
    marketing_opt_in   BOOLEAN NOT NULL DEFAULT TRUE,
    source             VARCHAR(128),
    opted_in_at        TIMESTAMP,
    opted_out_at       TIMESTAMP,
    created_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_customer_consent_customer ON customer_consent (customer_id);
CREATE INDEX IF NOT EXISTS idx_customer_consent_company ON customer_consent (company_id);

ALTER TABLE templates ADD COLUMN company_id BIGINT;
ALTER TABLE templates ADD COLUMN category VARCHAR(32) NOT NULL DEFAULT 'MARKETING';
ALTER TABLE templates ADD COLUMN meta_category VARCHAR(32);
ALTER TABLE templates ADD COLUMN meta_template_id VARCHAR(128);
ALTER TABLE templates ADD COLUMN header VARCHAR(1024);
ALTER TABLE templates ADD COLUMN body TEXT;
ALTER TABLE templates ADD COLUMN footer VARCHAR(512);
ALTER TABLE templates ADD COLUMN variables_json TEXT;
ALTER TABLE templates ADD COLUMN buttons_json TEXT;
ALTER TABLE templates ADD COLUMN updated_at TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_templates_company ON templates (company_id);
CREATE INDEX IF NOT EXISTS idx_templates_name ON templates (name);

ALTER TABLE campaigns ADD COLUMN template_id BIGINT;
ALTER TABLE campaigns ADD COLUMN template_name VARCHAR(255);
ALTER TABLE campaigns ADD COLUMN category VARCHAR(32);
ALTER TABLE campaigns ADD COLUMN language_code VARCHAR(20);
ALTER TABLE campaigns ADD COLUMN updated_at TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_campaigns_company ON campaigns (company_id);
CREATE INDEX IF NOT EXISTS idx_campaigns_created ON campaigns (created_at);

CREATE TABLE IF NOT EXISTS campaign_recipients (
    id                 BIGSERIAL PRIMARY KEY,
    company_id         BIGINT,
    campaign_id        BIGINT NOT NULL,
    customer_id        BIGINT,
    mobile             VARCHAR(20) NOT NULL,
    status             VARCHAR(40) NOT NULL DEFAULT 'PENDING',
    skip_reason        VARCHAR(64),
    wamid              VARCHAR(256),
    error_code         VARCHAR(32),
    error_message      TEXT,
    retryable          BOOLEAN NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_campaign_recipients_campaign ON campaign_recipients (campaign_id);
CREATE INDEX IF NOT EXISTS idx_campaign_recipients_mobile ON campaign_recipients (mobile);
CREATE INDEX IF NOT EXISTS idx_campaign_recipients_company ON campaign_recipients (company_id);
CREATE INDEX IF NOT EXISTS idx_campaign_recipients_wamid ON campaign_recipients (wamid);

CREATE TABLE IF NOT EXISTS message_events (
    id                 BIGSERIAL PRIMARY KEY,
    company_id         BIGINT,
    customer_id        BIGINT,
    campaign_id        BIGINT,
    template_name      VARCHAR(255),
    category           VARCHAR(32),
    wamid              VARCHAR(256),
    status             VARCHAR(40) NOT NULL,
    error_code         VARCHAR(32),
    error_message      TEXT,
    created_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_message_events_wamid ON message_events (wamid);
CREATE INDEX IF NOT EXISTS idx_message_events_campaign ON message_events (campaign_id);
CREATE INDEX IF NOT EXISTS idx_message_events_company ON message_events (company_id);
CREATE INDEX IF NOT EXISTS idx_message_events_created ON message_events (created_at);

ALTER TABLE messages ADD COLUMN campaign_id BIGINT;
ALTER TABLE messages ADD COLUMN template_name VARCHAR(255);
ALTER TABLE messages ADD COLUMN error_code VARCHAR(32);
ALTER TABLE messages ADD COLUMN error_message TEXT;

CREATE INDEX IF NOT EXISTS idx_messages_wamid ON messages (wa_message_id);
CREATE INDEX IF NOT EXISTS idx_messages_company ON messages (company_id);
CREATE INDEX IF NOT EXISTS idx_messages_campaign ON messages (campaign_id);

UPDATE customers
SET marketing_eligibility = 'ELIGIBLE',
    marketing_opt_in = TRUE,
    marketing_opt_in_source = 'legacy-seed'
WHERE mobile = '917506426501';

INSERT INTO customers (company_id, mobile, name, opted_in, marketing_eligibility, marketing_opt_in, marketing_opt_in_source)
SELECT c.id, '917718986249', 'Amit', TRUE, 'ELIGIBLE', TRUE, 'seed'
FROM companies c
WHERE c.name = 'Altitude Labs'
  AND NOT EXISTS (SELECT 1 FROM customers WHERE mobile = '917718986249');

INSERT INTO customers (company_id, mobile, name, opted_in, marketing_eligibility, marketing_opt_in, marketing_opt_in_source)
SELECT c.id, '917718884343', 'Bharat', TRUE, 'WAITING_FOR_ENGAGEMENT', TRUE, 'seed'
FROM companies c
WHERE c.name = 'Altitude Labs'
  AND NOT EXISTS (SELECT 1 FROM customers WHERE mobile = '917718884343');

INSERT INTO templates (company_id, name, language_code, status, category, body, footer, variables_json)
SELECT 1, 'order_confirmation', 'en', 'APPROVED', 'UTILITY',
       'Hi {{1}},' || CHR(10) || CHR(10) ||
       'Your order {{2}} has been confirmed.' || CHR(10) || CHR(10) ||
       'Order amount: ₹{{3}}.' || CHR(10) || CHR(10) ||
       'We will notify you when your order is shipped.' || CHR(10) || CHR(10) ||
       'Thank you,' || CHR(10) || 'Altitude Labs',
       NULL, '["name","orderId","amount"]'
WHERE NOT EXISTS (SELECT 1 FROM templates WHERE name = 'order_confirmation');

INSERT INTO templates (company_id, name, language_code, status, category, body, footer, variables_json)
SELECT 1, 'order_shipped', 'en', 'APPROVED', 'UTILITY',
       'Hi {{1}},' || CHR(10) || CHR(10) ||
       'Your order {{2}} has been shipped.' || CHR(10) || CHR(10) ||
       'Tracking number: {{3}}.' || CHR(10) || CHR(10) ||
       'Expected delivery: {{4}}.',
       NULL, '["name","orderId","tracking","eta"]'
WHERE NOT EXISTS (SELECT 1 FROM templates WHERE name = 'order_shipped');

INSERT INTO templates (company_id, name, language_code, status, category, body, footer, variables_json)
SELECT 1, 'payment_received', 'en', 'APPROVED', 'UTILITY',
       'Hi {{1}},' || CHR(10) || CHR(10) ||
       'We received your payment of ₹{{2}} for order {{3}}.' || CHR(10) || CHR(10) ||
       'Payment status: Successful.',
       NULL, '["name","amount","orderId"]'
WHERE NOT EXISTS (SELECT 1 FROM templates WHERE name = 'payment_received');

INSERT INTO templates (company_id, name, language_code, status, category, body, footer, variables_json)
SELECT 1, 'delivery_update', 'en', 'APPROVED', 'UTILITY',
       'Hi {{1}},' || CHR(10) || CHR(10) ||
       'Your order {{2}} is out for delivery.' || CHR(10) || CHR(10) ||
       'Expected delivery: {{3}}.',
       NULL, '["name","orderId","eta"]'
WHERE NOT EXISTS (SELECT 1 FROM templates WHERE name = 'delivery_update');

INSERT INTO templates (company_id, name, language_code, status, category, body, footer, variables_json)
SELECT 1, 'appointment_reminder', 'en', 'APPROVED', 'UTILITY',
       'Hi {{1}},' || CHR(10) || CHR(10) ||
       'This is a reminder for your appointment on {{2}} at {{3}}.',
       NULL, '["name","date","time"]'
WHERE NOT EXISTS (SELECT 1 FROM templates WHERE name = 'appointment_reminder');

INSERT INTO templates (company_id, name, language_code, status, category, body, footer, buttons_json, variables_json)
SELECT 1, 'mountain_blood_product_intro', 'en', 'APPROVED', 'MARKETING',
       'Hey {{1}},' || CHR(10) || CHR(10) ||
       'Your routine deserves more than another shortcut.' || CHR(10) || CHR(10) ||
       'Meet Mountain Blood — Altitude Labs’ Himalayan Shilajit Resin, altitude-sourced and purity-screened for a disciplined daily ritual.' || CHR(10) || CHR(10) ||
       '20 g jar | ₹2,499' || CHR(10) || CHR(10) ||
       'Tap Check Details to explore the product.' || CHR(10) || CHR(10) ||
       'Reply STOP to unsubscribe.',
       'Altitude Labs',
       '[{"type":"CTA_URL","text":"Check Details","url":"https://www.altitudelabs.in/"}]',
       '["name"]'
WHERE NOT EXISTS (SELECT 1 FROM templates WHERE name = 'mountain_blood_product_intro');

INSERT INTO templates (company_id, name, language_code, status, category, body, variables_json)
SELECT 1, 'altitude_welcome_promo', 'en', 'APPROVED', 'MARKETING',
       'Hey {{1}}, welcome promo {{2}}.',
       '["name","promoCode"]'
WHERE NOT EXISTS (SELECT 1 FROM templates WHERE name = 'altitude_welcome_promo');

--rollback DROP TABLE IF EXISTS message_events; DROP TABLE IF EXISTS campaign_recipients; DROP TABLE IF EXISTS customer_consent;
