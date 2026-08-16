-- Ensure Meta error payloads fit (H2/JPA may have narrowed TEXT to VARCHAR(255))
ALTER TABLE messages ALTER COLUMN meta_errors_json SET DATA TYPE CLOB;
