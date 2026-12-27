-- #124 인수인계 댓글 수정 시각
-- 수정하지 않은 댓글은 null로 둔다.

alter table board_comment_tb
    add column updated_at datetime(6) null;
