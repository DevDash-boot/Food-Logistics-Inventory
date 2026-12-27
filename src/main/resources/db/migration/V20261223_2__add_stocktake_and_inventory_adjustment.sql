-- 창고별 실사 작업. 실사 완료 전에는 완료 시각을 비워 둔다.
CREATE TABLE stocktake_tb (
    id BIGINT NOT NULL AUTO_INCREMENT,
    organization_id BIGINT NOT NULL,
    warehouse_id BIGINT NOT NULL,
    status ENUM('IN_PROGRESS', 'COMPLETED', 'ADJUSTED') NOT NULL,
    started_at DATETIME(6) NOT NULL,
    completed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_stocktake_organization FOREIGN KEY (organization_id) REFERENCES organization_tb (id),
    CONSTRAINT fk_stocktake_warehouse FOREIGN KEY (warehouse_id) REFERENCES warehouse (id)
) ENGINE=InnoDB;

-- 실사 시작 당시 수량과 버전을 보존하고, 부분 조정 후 비교할 버전은 별도로 관리한다.
CREATE TABLE stocktake_line_tb (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stocktake_id BIGINT NOT NULL,
    inventory_balance_id BIGINT NOT NULL,
    system_quantity INT NOT NULL,
    counted_quantity INT NULL,
    adjusted_quantity INT NOT NULL DEFAULT 0,
    balance_version BIGINT NOT NULL,
    expected_balance_version BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_stocktake_line_stocktake_balance UNIQUE (stocktake_id, inventory_balance_id),
    CONSTRAINT fk_stocktake_line_stocktake FOREIGN KEY (stocktake_id) REFERENCES stocktake_tb (id),
    CONSTRAINT fk_stocktake_line_balance FOREIGN KEY (inventory_balance_id) REFERENCES inventory_balance_tb (id),
    CONSTRAINT ck_stocktake_line_nonnegative CHECK (
        system_quantity >= 0 AND (counted_quantity IS NULL OR counted_quantity >= 0)
    )
) ENGINE=InnoDB;

-- 실사 상세 한 건에 여러 번의 부분 조정을 허용한다. 차감은 음수로 기록한다.
CREATE TABLE inventory_adjustment_tb (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stocktake_line_id BIGINT NOT NULL,
    quantity_delta INT NOT NULL,
    reason_type ENUM('DAMAGE', 'LOSS', 'COUNT_ERROR', 'RECEIVING_ERROR', 'SHIPPING_ERROR', 'OTHER') NOT NULL,
    reason VARCHAR(255) NOT NULL,
    approver_id BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_inventory_adjustment_line FOREIGN KEY (stocktake_line_id) REFERENCES stocktake_line_tb (id),
    CONSTRAINT fk_inventory_adjustment_approver FOREIGN KEY (approver_id) REFERENCES user_tb (id),
    CONSTRAINT ck_inventory_adjustment_nonzero CHECK (quantity_delta <> 0)
) ENGINE=InnoDB;
