-- 부분 조정은 여러 건 허용하되 동일한 승인 요청은 한 번만 반영한다.
ALTER TABLE inventory_adjustment_tb
    ADD COLUMN request_id VARCHAR(36) NULL;

-- 기존 승인 이력은 신규 요청의 UUID와 겹치지 않는 고유값으로 채운다.
UPDATE inventory_adjustment_tb
SET request_id = CONCAT('legacy-', id)
WHERE request_id IS NULL;

ALTER TABLE inventory_adjustment_tb
    MODIFY COLUMN request_id VARCHAR(36) NOT NULL,
    ADD CONSTRAINT uk_inventory_adjustment_request_id UNIQUE (request_id);
