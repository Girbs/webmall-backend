-- Recovery is independent of company invitations. Requesting a link must not end active sessions.
alter table app_user add column reset_hash varchar(64);
alter table app_user add column reset_expires_at timestamp with time zone;
create unique index uq_app_user_reset_hash on app_user(reset_hash);
