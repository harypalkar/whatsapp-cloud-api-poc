-- RELAYVO / WhatsFlow campaign platform extensions (PostgreSQL)
-- Extends existing campaigns / campaign_recipients / customers — does NOT duplicate core tables.

-- Campaign enrichment
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS description TEXT;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS objective VARCHAR(64);
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS channel VARCHAR(32) DEFAULT 'WHATSAPP';
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS sender_phone_number_id VARCHAR(64);
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS template_id UUID;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS schedule_type VARCHAR(32) DEFAULT 'IMMEDIATE';
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS timezone VARCHAR(64) DEFAULT 'Asia/Kolkata';
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS recurrence_type VARCHAR(32);
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS start_date TIMESTAMPTZ;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS end_date TIMESTAMPTZ;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS budget NUMERIC(18,2);
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS cost NUMERIC(18,2) DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS tracking_params_json TEXT;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS approval_required BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(1000);
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS total_audience INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS eligible_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS sent_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS delivered_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS read_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS failed_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS reply_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS lead_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS conversion_count INT NOT NULL DEFAULT 0;
ALTER TABLE campaigns ADD COLUMN IF NOT EXISTS revenue NUMERIC(18,2) DEFAULT 0;

CREATE UNIQUE INDEX IF NOT EXISTS uq_campaigns_tenant_idempotency
    ON campaigns (tenant_id, idempotency_key) WHERE idempotency_key IS NOT NULL AND deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_campaigns_tenant_status ON campaigns (tenant_id, status);
CREATE INDEX IF NOT EXISTS idx_campaigns_tenant_created ON campaigns (tenant_id, created_date DESC);

-- Recipient lifecycle timestamps
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS template_id UUID;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS variant_id UUID;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS execution_id UUID;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS queued_at TIMESTAMPTZ;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS processing_at TIMESTAMPTZ;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS sent_at TIMESTAMPTZ;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS delivered_at TIMESTAMPTZ;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS read_at TIMESTAMPTZ;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS failed_at TIMESTAMPTZ;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS lead_id UUID;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS conversion_id UUID;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS intent VARCHAR(64);
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS retry_count INT NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_camp_recip_wa ON campaign_recipients (wa_message_id);
CREATE INDEX IF NOT EXISTS idx_camp_recip_customer ON campaign_recipients (customer_id);
CREATE INDEX IF NOT EXISTS idx_camp_recip_status ON campaign_recipients (campaign_id, status);

-- Lead enrichment
ALTER TABLE leads ADD COLUMN IF NOT EXISTS priority VARCHAR(32) DEFAULT 'MEDIUM';
ALTER TABLE leads ADD COLUMN IF NOT EXISTS estimated_value NUMERIC(18,2);
ALTER TABLE leads ADD COLUMN IF NOT EXISTS actual_value NUMERIC(18,2);
ALTER TABLE leads ADD COLUMN IF NOT EXISTS converted_at TIMESTAMPTZ;
ALTER TABLE leads ADD COLUMN IF NOT EXISTS intent VARCHAR(64);

CREATE TABLE IF NOT EXISTS campaign_variants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL REFERENCES campaigns(id),
    code VARCHAR(8) NOT NULL,
    name VARCHAR(255) NOT NULL,
    template_name VARCHAR(255),
    promo_code VARCHAR(64),
    split_percent INT NOT NULL DEFAULT 50,
    sent_count INT NOT NULL DEFAULT 0,
    delivered_count INT NOT NULL DEFAULT 0,
    read_count INT NOT NULL DEFAULT 0,
    reply_count INT NOT NULL DEFAULT 0,
    lead_count INT NOT NULL DEFAULT 0,
    conversion_count INT NOT NULL DEFAULT 0,
    revenue NUMERIC(18,2) DEFAULT 0,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_campaign_variant UNIQUE (campaign_id, code)
);

CREATE TABLE IF NOT EXISTS campaign_audiences (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL REFERENCES campaigns(id),
    name VARCHAR(255) NOT NULL,
    source_type VARCHAR(32) NOT NULL DEFAULT 'CRM',
    segment_id UUID,
    filter_json TEXT,
    total_count INT NOT NULL DEFAULT 0,
    valid_count INT NOT NULL DEFAULT 0,
    invalid_count INT NOT NULL DEFAULT 0,
    duplicate_count INT NOT NULL DEFAULT 0,
    opted_out_count INT NOT NULL DEFAULT 0,
    blacklisted_count INT NOT NULL DEFAULT 0,
    eligible_count INT NOT NULL DEFAULT 0,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_camp_aud_campaign ON campaign_audiences (campaign_id);

CREATE TABLE IF NOT EXISTS campaign_executions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL REFERENCES campaigns(id),
    execution_number INT NOT NULL DEFAULT 1,
    status VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    idempotency_key VARCHAR(128),
    scheduled_for TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    queued_count INT NOT NULL DEFAULT 0,
    sent_count INT NOT NULL DEFAULT 0,
    failed_count INT NOT NULL DEFAULT 0,
    error_message VARCHAR(1000),
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_camp_exec_idem
    ON campaign_executions (tenant_id, idempotency_key) WHERE idempotency_key IS NOT NULL AND deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_camp_exec_campaign ON campaign_executions (campaign_id, status);

CREATE TABLE IF NOT EXISTS campaign_approvals (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL REFERENCES campaigns(id),
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    submitted_by UUID,
    reviewed_by UUID,
    submitted_at TIMESTAMPTZ,
    reviewed_at TIMESTAMPTZ,
    comments VARCHAR(1000),
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS campaign_approval_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL,
    approval_id UUID,
    action VARCHAR(32) NOT NULL,
    actor_user_id UUID,
    reason VARCHAR(1000),
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS campaign_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL,
    campaign_recipient_id UUID,
    event_type VARCHAR(64) NOT NULL,
    event_time TIMESTAMPTZ NOT NULL DEFAULT now(),
    metadata_json TEXT,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_camp_events_type ON campaign_events (campaign_id, event_type);

CREATE TABLE IF NOT EXISTS campaign_errors (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL,
    campaign_recipient_id UUID,
    meta_message_id VARCHAR(128),
    error_code VARCHAR(64),
    error_message VARCHAR(1000),
    retryable BOOLEAN NOT NULL DEFAULT FALSE,
    retry_count INT NOT NULL DEFAULT 0,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS customer_segments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000),
    match_type VARCHAR(8) NOT NULL DEFAULT 'AND',
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS customer_segment_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    segment_id UUID NOT NULL REFERENCES customer_segments(id),
    field_name VARCHAR(128) NOT NULL,
    operator VARCHAR(32) NOT NULL,
    value_text VARCHAR(500),
    sort_order INT NOT NULL DEFAULT 0,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS conversions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID,
    customer_id UUID NOT NULL,
    lead_id UUID,
    campaign_recipient_id UUID,
    amount NUMERIC(18,2) NOT NULL DEFAULT 0,
    currency VARCHAR(3) NOT NULL DEFAULT 'INR',
    source VARCHAR(64) DEFAULT 'CAMPAIGN',
    converted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    metadata_json TEXT,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_conversions_campaign ON conversions (tenant_id, campaign_id);

CREATE TABLE IF NOT EXISTS customer_consents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    channel VARCHAR(32) NOT NULL DEFAULT 'WHATSAPP',
    consented BOOLEAN NOT NULL DEFAULT TRUE,
    source VARCHAR(64),
    consented_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

-- Follow-up config for no-reply automation (minutes; demo can use 5)
CREATE TABLE IF NOT EXISTS campaign_follow_up_configs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL REFERENCES campaigns(id),
    wait_minutes INT NOT NULL DEFAULT 1440,
    template_name VARCHAR(255),
    message_body TEXT,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
