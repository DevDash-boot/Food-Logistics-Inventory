CREATE TABLE quality_hold_tb (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    inbound_order_id BIGINT NULL,
    return_order_id BIGINT NULL,
    inventory_lot_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    remaining_quantity INT NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    source_type ENUM('INBOUND', 'RETURN') NOT NULL,
    status ENUM('HELD', 'RELEASED', 'RETURNED_TO_SUPPLIER', 'DISPOSED') NOT NULL,
    handled_by_staff BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_hold_inbound_lot UNIQUE (inbound_order_id, inventory_lot_id),
    CONSTRAINT fk_hold_inbound FOREIGN KEY (inbound_order_id) REFERENCES inbound_order_tb(id),
    CONSTRAINT fk_hold_return FOREIGN KEY (return_order_id) REFERENCES return_order_tb(id),
    CONSTRAINT fk_hold_lot FOREIGN KEY (inventory_lot_id) REFERENCES inventory_lot_tb(id),
    CONSTRAINT fk_hold_staff FOREIGN KEY (handled_by_staff) REFERENCES user_tb(id),
    CONSTRAINT chk_hold_quantity CHECK (quantity > 0 AND remaining_quantity BETWEEN 0 AND quantity),
    CONSTRAINT chk_hold_source CHECK (
        (source_type = 'INBOUND' AND inbound_order_id IS NOT NULL AND return_order_id IS NULL)
        OR (source_type = 'RETURN' AND return_order_id IS NOT NULL AND inbound_order_id IS NULL)
    )
) ENGINE=InnoDB;

CREATE TABLE return_to_supplier_tb (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    inbound_order_id BIGINT NOT NULL,
    quality_hold_id BIGINT NOT NULL,
    return_quantity INT NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    processed_by_staff BIGINT NOT NULL,
    processed_at DATETIME(6) NULL,
    CONSTRAINT fk_supplier_return_order FOREIGN KEY (inbound_order_id) REFERENCES inbound_order_tb(id),
    CONSTRAINT fk_supplier_return_hold FOREIGN KEY (quality_hold_id) REFERENCES quality_hold_tb(id),
    CONSTRAINT fk_supplier_return_staff FOREIGN KEY (processed_by_staff) REFERENCES user_tb(id),
    CONSTRAINT chk_supplier_return_quantity CHECK (return_quantity > 0)
) ENGINE=InnoDB;

-- 기존 검수 중 입고 확정 전이거나 전량 불합격이어서 LOT가 없던 건만 연결한다.
INSERT INTO inventory_lot_tb (product_id, lot_number, manufactured_date, expiration_date)
SELECT l.product_id, CONCAT('LOT-', DATE_FORMAT(r.manufacture_date, '%Y%m%d'), '-', r.id),
       DATE(r.manufacture_date), DATE(r.expiration_date)
FROM receiving_inspection_tb r
JOIN inbound_line_tb l ON l.id = r.inbound_line_id
WHERE r.inventory_lot_id IS NULL;

UPDATE receiving_inspection_tb r
JOIN inbound_line_tb l ON l.id = r.inbound_line_id
JOIN inventory_lot_tb lot ON lot.product_id = l.product_id
    AND lot.lot_number = CONCAT('LOT-', DATE_FORMAT(r.manufacture_date, '%Y%m%d'), '-', r.id)
SET r.inventory_lot_id = lot.id
WHERE r.inventory_lot_id IS NULL;

-- 검수 당시 불합격 수량만 격리하고 기존 합격 수량 및 가용 재고는 변경하지 않는다.
INSERT INTO quality_hold_tb (inbound_order_id, inventory_lot_id, quantity, remaining_quantity,
                             reason, source_type, status, handled_by_staff, created_at)
SELECT l.inbound_order_id, r.inventory_lot_id, r.fail_quantity, r.fail_quantity,
       r.reason, 'INBOUND', 'HELD', r.inspector, r.inspected_at
FROM receiving_inspection_tb r
JOIN inbound_line_tb l ON l.id = r.inbound_line_id
WHERE r.fail_quantity > 0;
