-- #124 인수인계에 연결하는 출고 요청 번호
-- 번호만 저장하고 외래키는 두지 않는다.

alter table board_post_tb
    add column outbound_order_id bigint null;
