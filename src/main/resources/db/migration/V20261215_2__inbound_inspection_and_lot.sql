-- V1 검수 기록에는 판정, 수량, 제조일과 유통기한이 없다.
-- 기존 검수나 중복 LOT가 있으면 영구 테이블을 변경하기 전에 중단한다.
CREATE TEMPORARY TABLE inbound_v20261215_2_precheck (
    existing_inspections BIGINT NOT NULL,
    duplicate_product_lots BIGINT NOT NULL,
    CONSTRAINT chk_inbound_legacy_inspections CHECK (existing_inspections = 0),
    CONSTRAINT chk_inbound_duplicate_product_lots CHECK (duplicate_product_lots = 0)
);

INSERT INTO inbound_v20261215_2_precheck
SELECT EXISTS (SELECT 1 FROM receiving_inspection_tb),
       EXISTS (SELECT 1 FROM inventory_lot_tb GROUP BY product_id, lot_number HAVING COUNT(*) > 1);

DROP TEMPORARY TABLE inbound_v20261215_2_precheck;

ALTER TABLE inbound_order_tb
    MODIFY COLUMN status ENUM ('CANCELLED','COMPLETED','FAILED','INSPECTING','PASSED',
                               'PUTAWAY_PENDING','REQUESTED','PARTIAL_PASSED') NOT NULL;

ALTER TABLE inventory_lot_tb
    ADD CONSTRAINT uk_inbound_lot_product_number UNIQUE (product_id, lot_number);

ALTER TABLE receiving_inspection_tb
    MODIFY COLUMN reason VARCHAR(1000) NULL,
    ADD COLUMN result ENUM ('FAILED','PASSED','PARTIAL_PASS') NOT NULL,
    ADD COLUMN received_quantity INT NOT NULL,
    ADD COLUMN pass_quantity INT NOT NULL,
    ADD COLUMN fail_quantity INT NOT NULL,
    ADD COLUMN manufacture_date DATETIME(6) NOT NULL,
    ADD COLUMN expiration_date DATETIME(6) NOT NULL,
    ADD COLUMN temperature DECIMAL(5,2) NULL,
    ADD COLUMN inventory_lot_id BIGINT NULL,
    ADD CONSTRAINT uk_inbound_inspection_lot UNIQUE (inventory_lot_id),
    ADD CONSTRAINT fk_inbound_inspection_lot FOREIGN KEY (inventory_lot_id) REFERENCES inventory_lot_tb (id),
    ADD CONSTRAINT chk_inbound_inspection_quantity CHECK (
        received_quantity > 0 AND pass_quantity >= 0 AND fail_quantity >= 0
        AND pass_quantity + fail_quantity = received_quantity
    );
