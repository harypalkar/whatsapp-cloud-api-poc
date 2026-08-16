-- Flow JSON must not be truncated on campaigns.tracking_params_json
ALTER TABLE campaigns ALTER COLUMN tracking_params_json SET DATA TYPE CLOB;
