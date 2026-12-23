CREATE TABLE putaway_task_tb (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    inbound_order_id BIGINT NOT NULL,
    inventory_lot_id BIGINT NOT NULL,
    assignee_id BIGINT NULL,
    status ENUM('PENDING', 'IN_PROGRESS', 'COMPLETED', 'ON_HOLD', 'CANCELLED') NOT NULL,
    planned_quantity INT NOT NULL,
    remaining_quantity INT NOT NULL,
    hold_reason VARCHAR(1000) NULL,
    held_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    started_at DATETIME(6) NULL,
    completed_at DATETIME(6) NULL,
    held_at DATETIME(6) NULL,
    CONSTRAINT uk_putaway_order_lot UNIQUE (inbound_order_id, inventory_lot_id),
    CONSTRAINT fk_putaway_order FOREIGN KEY (inbound_order_id) REFERENCES inbound_order_tb(id),
    CONSTRAINT fk_putaway_lot FOREIGN KEY (inventory_lot_id) REFERENCES inventory_lot_tb(id),
    CONSTRAINT fk_putaway_assignee FOREIGN KEY (assignee_id) REFERENCES user_tb(id),
    CONSTRAINT fk_putaway_held_by FOREIGN KEY (held_by) REFERENCES user_tb(id),
    CONSTRAINT chk_putaway_quantity CHECK (
        planned_quantity > 0 AND remaining_quantity BETWEEN 0 AND planned_quantity
    ),
    CONSTRAINT chk_putaway_completed CHECK ((status = 'COMPLETED') = (remaining_quantity = 0))
) ENGINE=InnoDB;

CREATE TABLE putaway_line_tb (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    processor_id BIGINT NOT NULL,
    quantity INT NOT NULL,
    remaining_quantity INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_putaway_line_task FOREIGN KEY (task_id) REFERENCES putaway_task_tb(id),
    CONSTRAINT fk_putaway_line_location FOREIGN KEY (location_id) REFERENCES storage_location(id),
    CONSTRAINT fk_putaway_line_processor FOREIGN KEY (processor_id) REFERENCES user_tb(id),
    CONSTRAINT chk_putaway_line_quantity CHECK (quantity > 0 AND remaining_quantity >= 0)
) ENGINE=InnoDB;

-- 도입 전에 입고를 확정한 주문의 합격분도 작업 목록에 포함한다. 재고는 적치할 때만 증가한다.
INSERT INTO putaway_task_tb (inbound_order_id, inventory_lot_id, status,
                             planned_quantity, remaining_quantity, created_at)
SELECT o.id, r.inventory_lot_id, 'PENDING', r.pass_quantity, r.pass_quantity, CURRENT_TIMESTAMP(6)
FROM inbound_order_tb o
JOIN inbound_line_tb l ON l.inbound_order_id = o.id
JOIN receiving_inspection_tb r ON r.inbound_line_id = l.id
WHERE o.status = 'PUTAWAY_PENDING' AND r.pass_quantity > 0;
