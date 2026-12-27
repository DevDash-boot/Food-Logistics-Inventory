-- 기존 상품에도 기본 정책을 적용한다. 0일은 유효한 설정값이다.
ALTER TABLE product
    ADD COLUMN imminent_days INT NOT NULL DEFAULT 7,
    ADD COLUMN min_shippable_days INT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_product_imminent_days_nonnegative CHECK (imminent_days >= 0),
    ADD CONSTRAINT ck_product_min_shippable_days_nonnegative CHECK (min_shippable_days >= 0);
