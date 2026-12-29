-- Platform reward administration. Additive only: V59 and V60 history is untouched.
-- Platform-wide actions (no single merchant) are audited with a null company.
alter table platform_audit alter column company_id drop not null;

-- Per-customer limit for coupon rules (null means no per-customer limit).
alter table reward_rule add column per_customer_limit int check(per_customer_limit is null or per_customer_limit>0);

-- Vouchers can expire or be revoked by the platform. A revoked voucher keeps its history.
alter table reward_coupon add column expires_at timestamp with time zone;
alter table reward_coupon add column revoked_at timestamp with time zone;
alter table reward_coupon add column revoked_by bigint references app_user(id);
alter table reward_coupon add column revoke_reason varchar(500);
alter table reward_coupon add constraint ck_revoked check(
  (revoked_at is null and revoked_by is null and revoke_reason is null) or
  (revoked_at is not null and revoked_by is not null and revoke_reason is not null and credit_type is not null));

-- New columns are appended so the view can be replaced in place.
create or replace view wallet_credit as
select c.user_id,c.code,c.credit_type,c.credit_currency currency,c.face_value,
 c.face_value-coalesce((select sum(d.contribution-d.restored) from reward_redemption d
 where d.code=c.code and d.released_at is null),0) balance,
 case when c.revoked_at is not null then 'REVOKED'
      when c.expires_at is not null and c.expires_at<=current_timestamp then 'EXPIRED'
      else 'ACTIVE' end status,
 c.expires_at
from reward_coupon c where c.credit_type is not null;
