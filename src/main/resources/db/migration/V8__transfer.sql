-- Kept for the lifetime of the operation. Never store a raw request key or file here.
CREATE TABLE transfer_receipts (
    key_hash BINARY(32) PRIMARY KEY,
    payload_hash BINARY(32) NOT NULL,
    result_id BIGINT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX(created_at)
) ENGINE=InnoDB;
