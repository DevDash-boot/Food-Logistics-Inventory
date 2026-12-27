-- 각 테이블의 컬럼 변경과 사용자 외래키 재설정을 한 문장에서 처리한다.
ALTER TABLE quality_hold_tb
    DROP FOREIGN KEY fk_hold_staff,
    CHANGE COLUMN handled_by_staff processor BIGINT NULL,
    ADD CONSTRAINT fk_hold_processor FOREIGN KEY (processor) REFERENCES user_tb(id);

ALTER TABLE return_to_supplier_tb
    DROP FOREIGN KEY fk_supplier_return_staff,
    CHANGE COLUMN processed_by_staff processor BIGINT NOT NULL,
    ADD CONSTRAINT fk_supplier_return_processor FOREIGN KEY (processor) REFERENCES user_tb(id);
