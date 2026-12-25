-- Old permanent links must never become activation credentials.
alter table app_user add column password_hash varchar(255);
alter table company_user add column salesforce_account_id varchar(18);
alter table company_user add column salesforce_contact_id varchar(18);
alter table company_user add column activation_hash varchar(64);
alter table company_user add column activation_expires_at timestamp with time zone;
-- Expired, unbound invitations require verified reconciliation before reissue.
update company_user set activation_expires_at = current_timestamp where token is not null;
drop index uq_company_user_token;
alter table company_user drop column token;
create unique index uq_company_user_sf_account on company_user(salesforce_account_id);
create unique index uq_company_user_activation on company_user(activation_hash);
