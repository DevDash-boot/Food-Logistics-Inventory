ALTER TABLE payment_tb
    ADD COLUMN refund_reason VARCHAR(255) NULL,
    ADD COLUMN refund_requested_by BIGINT NULL,
    ADD COLUMN refund_requested_at DATETIME(6) NULL,
    ADD CONSTRAINT fk_payment_refund_requested_by
        FOREIGN KEY (refund_requested_by) REFERENCES user_tb(id);