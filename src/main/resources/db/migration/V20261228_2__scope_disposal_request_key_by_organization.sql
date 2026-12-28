-- 기존 폐기 요청에 재고 소유 조직을 연결한다.
ALTER TABLE inventory_disposal_request_tb
    ADD COLUMN organization_id BIGINT NULL;

UPDATE inventory_disposal_request_tb r
    JOIN inventory_balance_tb b ON b.id = r.inventory_balance_id
    JOIN inventory_lot_tb l ON l.id = b.inventory_lot_id
    JOIN product p ON p.id = l.product_id
    SET r.organization_id = p.organization_id;

ALTER TABLE inventory_disposal_request_tb
    MODIFY COLUMN organization_id BIGINT NOT NULL,
DROP INDEX uk_inventory_disposal_request_key,
    ADD CONSTRAINT fk_disposal_request_organization
        FOREIGN KEY (organization_id) REFERENCES organization_tb(id),
    ADD CONSTRAINT uk_disposal_request_org_key
        UNIQUE (organization_id, request_key);