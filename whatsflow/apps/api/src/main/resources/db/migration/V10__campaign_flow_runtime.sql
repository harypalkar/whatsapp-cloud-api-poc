-- Interactive campaign flow runtime (extends existing campaign platform; does not replace blast tables)

CREATE TABLE IF NOT EXISTS campaign_versions (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL,
    version_no INT NOT NULL DEFAULT 1,
    flow_json CLOB NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMPTZ,
    created_by UUID,
    created_date TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    modified_by UUID,
    modified_date TIMESTAMPTZ,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_campaign_versions_campaign ON campaign_versions (tenant_id, campaign_id);

CREATE TABLE IF NOT EXISTS campaign_states (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    campaign_id UUID NOT NULL,
    campaign_version_id UUID NOT NULL,
    execution_id UUID,
    customer_id UUID NOT NULL,
    current_node_id VARCHAR(128),
    state VARCHAR(32) NOT NULL DEFAULT 'NOT_STARTED',
    last_message_id UUID,
    last_reply_id UUID,
    last_provider_message_id VARCHAR(255),
    interest VARCHAR(128),
    product_interest VARCHAR(128),
    selected_option VARCHAR(255),
    last_activity_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    failure_reason VARCHAR(1000),
    created_by UUID,
    created_date TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    modified_by UUID,
    modified_date TIMESTAMPTZ,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_campaign_states_customer ON campaign_states (tenant_id, customer_id, state);
CREATE INDEX IF NOT EXISTS idx_campaign_states_campaign ON campaign_states (tenant_id, campaign_id);

CREATE TABLE IF NOT EXISTS webhook_provider_events (
    id UUID PRIMARY KEY,
    tenant_id UUID,
    provider_event_id VARCHAR(255) NOT NULL,
    event_type VARCHAR(64),
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    created_date TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    modified_by UUID,
    modified_date TIMESTAMPTZ,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_webhook_provider_event ON webhook_provider_events (provider_event_id);
