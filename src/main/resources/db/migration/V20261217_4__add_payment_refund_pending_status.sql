ALTER TABLE payment_tb
    MODIFY COLUMN status ENUM (
    'FAILED',
    'PAID',
    'PARTIAL_REFUNDED',
    'READY',
    'REFUNDED',
    'REFUND_PENDING'
    ) NOT NULL;