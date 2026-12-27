CREATE TABLE inventory_disposal_request_tb (
                                               id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                                               inventory_balance_id BIGINT NOT NULL,
                                               request_source VARCHAR(20) NOT NULL,
                                               request_key VARCHAR(100) NOT NULL,
                                               requested_quantity INT NOT NULL,
                                               disposed_quantity INT NOT NULL DEFAULT 0,
                                               reason VARCHAR(1000) NOT NULL,
                                               status VARCHAR(30) NOT NULL,
                                               requested_by BIGINT NULL,
                                               decided_by BIGINT NULL,
                                               rejection_reason VARCHAR(1000) NULL,
                                               requested_at DATETIME(6) NOT NULL,
                                               decided_at DATETIME(6) NULL,
                                               completed_at DATETIME(6) NULL,
                                               version BIGINT NOT NULL DEFAULT 0,

                                               CONSTRAINT uk_inventory_disposal_request_key UNIQUE (request_key),
                                               CONSTRAINT fk_inventory_disposal_request_balance
                                                   FOREIGN KEY (inventory_balance_id) REFERENCES inventory_balance_tb(id),
                                               CONSTRAINT fk_inventory_disposal_request_requested_by
                                                   FOREIGN KEY (requested_by) REFERENCES user_tb(id),
                                               CONSTRAINT fk_inventory_disposal_request_decided_by
                                                   FOREIGN KEY (decided_by) REFERENCES user_tb(id)
) ENGINE=InnoDB;

CREATE INDEX idx_inventory_disposal_request_status
    ON inventory_disposal_request_tb(status);

CREATE INDEX idx_inventory_disposal_request_balance
    ON inventory_disposal_request_tb(inventory_balance_id);