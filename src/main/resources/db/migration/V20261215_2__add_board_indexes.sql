-- #124 게시판 목록 조회 인덱스
-- 30만 건 실습에서 Table scan과 Sort를 없애는 것을 확인한 3개만 둔다. 측정 결과는 docs/기능/게시판.md 참고.

-- 조직별 최신 목록(공지·인수인계 유형별)
create index idx_board_post_list
    on board_post_tb (organization_id, post_type, created_at);

-- 인수인계 분류별 최신 목록
create index idx_board_post_category
    on board_post_tb (organization_id, post_type, category, created_at);

-- 작성자별 목록
create index idx_board_post_writer
    on board_post_tb (writer_id, created_at);
