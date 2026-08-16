ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_about VARCHAR(512);
ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_description VARCHAR(1000);
ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_email VARCHAR(255);
ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_websites_json TEXT;
ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_address VARCHAR(512);
ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_vertical VARCHAR(64);
ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_picture_url VARCHAR(1024);
ALTER TABLE whatsapp_accounts ADD COLUMN IF NOT EXISTS profile_synced_at TIMESTAMP;
