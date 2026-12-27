-- #124 공지 노출 기간
-- 둘 다 null이면 기간 제한 없이 고정한다.

alter table board_post_tb
    add column display_start_date date null,
    add column display_end_date date null;
