ALTER TABLE file_transfer DROP COLUMN source_ip;
ALTER TABLE file_transfer DROP COLUMN source_port;
ALTER TABLE file_transfer DROP COLUMN target_ip;
ALTER TABLE file_transfer DROP COLUMN target_port;
ALTER TABLE batch_transfer DROP COLUMN target_ip;
ALTER TABLE batch_transfer DROP COLUMN target_port;
ALTER TABLE directory_transfer DROP COLUMN target_ip;
ALTER TABLE directory_transfer DROP COLUMN target_port;
