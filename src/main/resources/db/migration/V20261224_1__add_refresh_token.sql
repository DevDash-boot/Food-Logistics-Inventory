create table refresh_token_tb (
    id bigint not null auto_increment,
    user_id bigint not null,
    token varchar(36) character set ascii collate ascii_bin not null,
    expired_at timestamp(6) not null,
    primary key (id),
    constraint uk_refresh_token_token unique (token),
    index idx_refresh_token_user (user_id),
    constraint fk_refresh_token_user foreign key (user_id) references user_tb (id)
);
