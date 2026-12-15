-- #124 공지사항·인수인계 게시판 테이블
-- 인덱스는 30만 건 실습에서 측정한 뒤 별도 마이그레이션으로 추가한다.

create table board_post_tb (
    pinned bit not null,
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    organization_id bigint not null,
    updated_at datetime(6) not null,
    writer_id bigint not null,
    title varchar(200) not null,
    content text not null,
    category enum ('INBOUND','INVENTORY','OUTBOUND','QUALITY'),
    post_type enum ('HANDOVER','NOTICE') not null,
    status enum ('DONE','OPEN'),
    primary key (id)
) engine=InnoDB;

create table board_comment_tb (
    created_at datetime(6) not null,
    id bigint not null auto_increment,
    post_id bigint not null,
    writer_id bigint not null,
    content varchar(1000) not null,
    primary key (id)
) engine=InnoDB;

alter table board_post_tb
   add constraint fk_board_post_organization
   foreign key (organization_id)
   references organization_tb (id);

alter table board_post_tb
   add constraint fk_board_post_writer
   foreign key (writer_id)
   references user_tb (id);

alter table board_comment_tb
   add constraint fk_board_comment_post
   foreign key (post_id)
   references board_post_tb (id);

alter table board_comment_tb
   add constraint fk_board_comment_writer
   foreign key (writer_id)
   references user_tb (id);
