CREATE TABLE disposal_record_tb (
                                    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                                    return_order_id BIGINT NOT NULL,
                                    quantity INT NOT NULL,
                                    reason VARCHAR(1000) NOT NULL,
                                    approver_id BIGINT NOT NULL,
                                    approved_at DATETIME(6) NOT NULL,

                                    CONSTRAINT fk_disposal_return_order
                                        FOREIGN KEY (return_order_id) REFERENCES return_order_tb(id),
                                    CONSTRAINT fk_disposal_approver
                                        FOREIGN KEY (approver_id) REFERENCES user_tb(id),
                                    CONSTRAINT chk_disposal_quantity
                                        CHECK (quantity > 0)
) ENGINE=InnoDB;