-- CRM / campaign tracking extensions (PostgreSQL / UAT / prod)

ALTER TABLE messages ADD COLUMN IF NOT EXISTS customer_id UUID;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS campaign_id UUID;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS template_name VARCHAR(255);
ALTER TABLE messages ADD COLUMN IF NOT EXISTS sent_at TIMESTAMPTZ;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS delivered_at TIMESTAMPTZ;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS read_at TIMESTAMPTZ;
ALTER TABLE messages ADD COLUMN IF NOT EXISTS failed_at TIMESTAMPTZ;

ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS phone_number VARCHAR(32);
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS message_id UUID;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS reply_received BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS replied_at TIMESTAMPTZ;
ALTER TABLE campaign_recipients ADD COLUMN IF NOT EXISTS failure_reason VARCHAR(500);

CREATE TABLE IF NOT EXISTS promo_codes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    campaign_id UUID,
    code VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    discount_type VARCHAR(32),
    discount_value DOUBLE PRECISION,
    start_date TIMESTAMPTZ,
    end_date TIMESTAMPTZ,
    usage_limit INT,
    usage_count INT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_promo_tenant_code ON promo_codes (tenant_id, lower(code)) WHERE deleted = FALSE;

CREATE TABLE IF NOT EXISTS leads (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    conversation_id UUID,
    campaign_id UUID,
    source VARCHAR(64) NOT NULL DEFAULT 'WHATSAPP',
    status VARCHAR(32) NOT NULL DEFAULT 'NEW',
    score INT NOT NULL DEFAULT 0,
    assigned_agent_id UUID,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_leads_tenant_customer ON leads (tenant_id, customer_id);

CREATE TABLE IF NOT EXISTS follow_up_tasks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    conversation_id UUID,
    lead_id UUID,
    assigned_agent_id UUID,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    due_date TIMESTAMPTZ,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS customer_timeline_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    event_reference_id UUID,
    event_description VARCHAR(500) NOT NULL,
    metadata_json TEXT,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_timeline_customer ON customer_timeline_events (tenant_id, customer_id, created_date DESC);

CREATE TABLE IF NOT EXISTS message_status_history (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    message_id UUID NOT NULL,
    old_status VARCHAR(32),
    new_status VARCHAR(32) NOT NULL,
    status_timestamp TIMESTAMPTZ,
    meta_message_id VARCHAR(128),
    error_code VARCHAR(64),
    error_message VARCHAR(500),
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS outbox_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID,
    event_type VARCHAR(64) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'CREATED',
    retry_count INT NOT NULL DEFAULT 0,
    published_at TIMESTAMPTZ,
    created_by UUID, created_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    modified_by UUID, modified_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted BOOLEAN NOT NULL DEFAULT FALSE, version BIGINT NOT NULL DEFAULT 0
);
