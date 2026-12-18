-- 같은 LOT가 여러 위치에 나뉘어도 각 위치에는 재고 행을 하나만 둔다.
CREATE TABLE inventory_balance_tb (
    id BIGINT NOT NULL AUTO_INCREMENT,
    inventory_lot_id BIGINT NOT NULL,
    storage_location_id BIGINT NOT NULL,
    available_quantity INT NOT NULL DEFAULT 0,
    allocated_quantity INT NOT NULL DEFAULT 0,
    quarantined_quantity INT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_inventory_balance_lot_location UNIQUE (inventory_lot_id, storage_location_id),
    CONSTRAINT fk_inventory_balance_lot FOREIGN KEY (inventory_lot_id) REFERENCES inventory_lot_tb (id),
    CONSTRAINT fk_inventory_balance_location FOREIGN KEY (storage_location_id) REFERENCES storage_location (id),
    CONSTRAINT ck_inventory_balance_nonnegative CHECK (
        available_quantity >= 0 AND allocated_quantity >= 0 AND quarantined_quantity >= 0
    )
) ENGINE=InnoDB;

-- 상태 간 이동은 감소한 수량과 증가한 수량을 한 행에 함께 기록한다.
CREATE TABLE inventory_transaction_tb (
    id BIGINT NOT NULL AUTO_INCREMENT,
    inventory_balance_id BIGINT NOT NULL,
    type ENUM('RECEIPT', 'PUTAWAY', 'ALLOCATION', 'RELEASE', 'SHIPMENT', 'RETURN',
              'QUARANTINE', 'SUPPLIER_RETURN', 'ADJUSTMENT', 'DISPOSAL', 'MOVE_OUT', 'MOVE_IN') NOT NULL,
    available_delta INT NOT NULL,
    allocated_delta INT NOT NULL,
    quarantined_delta INT NOT NULL,
    reference_type VARCHAR(50) NOT NULL,
    reference_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_inventory_transaction_balance FOREIGN KEY (inventory_balance_id) REFERENCES inventory_balance_tb (id),
    CONSTRAINT fk_inventory_transaction_user FOREIGN KEY (created_by) REFERENCES user_tb (id)
) ENGINE=InnoDB;
