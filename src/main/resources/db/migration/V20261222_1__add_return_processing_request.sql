CREATE TABLE return_processing_request_tb (
                                              id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                                              return_order_id BIGINT NOT NULL,
                                              request_key VARCHAR(100) NOT NULL,
                                              processing_type VARCHAR(20) NOT NULL,
                                              processed_by BIGINT NOT NULL,
                                              created_at DATETIME(6) NOT NULL,

                                              CONSTRAINT uk_return_processing_order_key
                                                  UNIQUE (return_order_id, request_key),
                                              CONSTRAINT fk_return_processing_return_order
                                                  FOREIGN KEY (return_order_id) REFERENCES return_order_tb(id),
                                              CONSTRAINT fk_return_processing_user
                                                  FOREIGN KEY (processed_by) REFERENCES user_tb(id)
) ENGINE=InnoDB;