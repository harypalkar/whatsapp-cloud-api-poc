-- Store full campaign JSON forms on audience snapshots
ALTER TABLE campaign_audiences ALTER COLUMN filter_json SET DATA TYPE CLOB;
ALTER TABLE messages ALTER COLUMN meta_errors_json SET DATA TYPE CLOB;
