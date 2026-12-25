-- 같은 LOT의 출발·도착 위치와 이동 단계별 처리자를 기록한다.
CREATE TABLE inventory_movement_tb (
    id BIGINT NOT NULL AUTO_INCREMENT,
    inventory_lot_id BIGINT NOT NULL,
    from_location_id BIGINT NOT NULL,
    to_location_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    reason VARCHAR(255) NOT NULL,
    status ENUM('REQUESTED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED') NOT NULL,
    cancel_reason ENUM('MANUAL_CANCEL', 'INSUFFICIENT_STOCK', 'INSUFFICIENT_CAPACITY') NULL,
    requested_by BIGINT NOT NULL,
    started_by BIGINT NULL,
    completed_by BIGINT NULL,
    cancelled_by BIGINT NULL,
    requested_at DATETIME(6) NOT NULL,
    started_at DATETIME(6) NULL,
    completed_at DATETIME(6) NULL,
    cancelled_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    INDEX ix_movement_lot_requested (inventory_lot_id, requested_at, id),
    CONSTRAINT fk_movement_lot FOREIGN KEY (inventory_lot_id) REFERENCES inventory_lot_tb (id),
    CONSTRAINT fk_movement_from_location FOREIGN KEY (from_location_id) REFERENCES storage_location (id),
    CONSTRAINT fk_movement_to_location FOREIGN KEY (to_location_id) REFERENCES storage_location (id),
    CONSTRAINT fk_movement_requested_by FOREIGN KEY (requested_by) REFERENCES user_tb (id),
    CONSTRAINT fk_movement_started_by FOREIGN KEY (started_by) REFERENCES user_tb (id),
    CONSTRAINT fk_movement_completed_by FOREIGN KEY (completed_by) REFERENCES user_tb (id),
    CONSTRAINT fk_movement_cancelled_by FOREIGN KEY (cancelled_by) REFERENCES user_tb (id),
    CONSTRAINT ck_movement_quantity CHECK (quantity > 0),
    CONSTRAINT ck_movement_locations CHECK (from_location_id <> to_location_id),
    CONSTRAINT ck_movement_start CHECK (
        (started_at IS NULL AND started_by IS NULL AND status IN ('REQUESTED', 'CANCELLED'))
        OR (started_at IS NOT NULL AND started_by IS NOT NULL AND status <> 'REQUESTED')
    ),
    CONSTRAINT ck_movement_completion CHECK (
        (status = 'COMPLETED' AND completed_at IS NOT NULL AND completed_by IS NOT NULL)
        OR (status <> 'COMPLETED' AND completed_at IS NULL AND completed_by IS NULL)
    ),
    -- 수동 취소는 시작 전에도 가능하며, 자동 취소는 시작 후에만 가능하다.
    CONSTRAINT ck_movement_cancellation CHECK (
        (status <> 'CANCELLED' AND cancel_reason IS NULL AND cancelled_at IS NULL AND cancelled_by IS NULL)
        OR (status = 'CANCELLED' AND cancelled_at IS NOT NULL AND cancel_reason IS NOT NULL AND (
            (cancel_reason = 'MANUAL_CANCEL' AND cancelled_by IS NOT NULL)
            OR (cancel_reason IN ('INSUFFICIENT_STOCK', 'INSUFFICIENT_CAPACITY')
                AND started_at IS NOT NULL AND cancelled_by IS NULL)
        ))
    )
) ENGINE=InnoDB;
