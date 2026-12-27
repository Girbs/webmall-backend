alter table customer alter column user_id drop not null;
alter table customer add column contact_email varchar(254);
alter table customer add column contact_name varchar(150);
alter table customer add column acquisition_source varchar(32);
alter table customer add column registering_user bigint references app_user(id);
alter table customer add column registering_company bigint references company(id);
alter table customer add column registering_branch bigint references branch(id);
alter table customer add column referred_by bigint references app_user(id);
alter table customer add column consent_at timestamp with time zone;
alter table customer add column guest_key varchar(64) unique;
alter table customer add column tracking_hash varchar(64) unique;
alter table customer add column tracking_until timestamp with time zone;
alter table customer add constraint ck_referral_identity check (referred_by <> user_id);
create index ix_acquired on customer(registering_company,registering_branch,registering_user);
create index ix_customer_referrer on customer(referred_by);
alter table sales_order drop constraint ck_checkout_address;
alter table sales_order add constraint ck_checkout_address check (
 (checkout_key is null and customer_id is not null and (customer_address_id is not null or group_reference is not null)
  and ship_recipient is not null and ship_line1 is not null and ship_city is not null
  and ship_postal_code is not null and ship_country is not null)
 or (checkout_key is not null and customer_address_id is null
  and ship_recipient is null and ship_line1 is null and ship_city is null
  and ship_postal_code is null and ship_country is null));
alter table sales_order add column agent_id bigint references app_user(id);
alter table app_user add column referral_code varchar(36) default gen_random_uuid() not null unique;
alter table app_user add column reward_points_balance bigint default 0 not null check(reward_points_balance>=0);
alter table customer add column activation_phone varchar(20);
