alter table user_tb
    add column failed_login_count int not null default 0,
    add column login_locked_until timestamp(6) null;
