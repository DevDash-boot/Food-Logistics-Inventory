-- #8 출고 요청 상품을 상품 테이블과 연결한다.
-- 상품 테이블에 없는 product_id로 만든 출고 요청이 남아 있으면 이 마이그레이션은 실패한다.

alter table outbound_line_tb
   add constraint FK_outbound_line_product
   foreign key (product_id)
   references product (id);
