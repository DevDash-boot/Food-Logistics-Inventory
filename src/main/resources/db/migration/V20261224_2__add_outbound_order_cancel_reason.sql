-- #8 출고 요청 취소 사유와 메모. 기존 취소 요청은 사유 없이 비어 있다.

alter table outbound_order_tb
    add column cancel_reason varchar(30) null,
    add column cancel_memo varchar(500) null;
