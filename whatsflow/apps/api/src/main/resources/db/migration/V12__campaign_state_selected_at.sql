-- Per-customer flow selection timestamp (Step 10 / 19)
ALTER TABLE campaign_states ADD COLUMN IF NOT EXISTS selected_at TIMESTAMPTZ;
