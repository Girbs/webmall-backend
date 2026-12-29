alter table reward_coupon add column credit_type varchar(12);
alter table reward_coupon add column credit_currency varchar(3);
alter table reward_coupon add column face_value numeric(19,4);
alter table reward_coupon add column operator_id bigint references app_user(id);
alter table reward_coupon add column memo varchar(500);
alter table reward_coupon add constraint ck_credit check (
 (credit_type is null and face_value is null and credit_currency is null) or
 (credit_type is not null and credit_type in ('GIFT','REFUND') and user_id is not null and
  credit_currency is not null and face_value is not null and face_value>0 and operator_id is not null and memo is not null));
create unique index uq_credit_issue on reward_coupon(source,credit_type);
alter table reward_redemption add column restored numeric(19,4) default 0 not null
 check(restored>=0 and restored<=contribution);
create view wallet_credit as
select c.user_id,c.code,c.credit_type,c.credit_currency currency,c.face_value,
 c.face_value-coalesce((select sum(d.contribution-d.restored) from reward_redemption d
 where d.code=c.code and d.released_at is null),0) balance
from reward_coupon c where c.credit_type is not null;

-- A receipt refund has no campaign kind. Preserve V59's existing campaign checks.
alter table reward_transaction alter column reward_id drop not null;
alter table reward_transaction alter column kind drop not null;
alter table reward_transaction add column payment_id bigint references payment(id);
alter table reward_transaction add column refund_key varchar(60);
alter table reward_transaction add column reason varchar(500);
alter table reward_transaction add column recorded_by bigint references app_user(id);
alter table reward_transaction add constraint uq_refund unique(company_id,refund_key);
alter table reward_transaction add constraint ck_refund check(
 (kind is null and reward_id is null and payment_id is not null and refund_key is not null
  and recorded_by is not null and reason is not null and original_id is null)
 or (kind is not null and reward_id is not null and payment_id is null and refund_key is null));
create index ix_refunded_payment on reward_transaction(payment_id);
create view reward_reconciliation as
 select s.*,coalesce(r.refunded,0) refunded,s.merchant_entitlement-coalesce(r.refunded,0)-coalesce(v.restored,0) net_entitlement,
 coalesce(v.restored,0) restored_credit,
 coalesce(v.vouchers,0) voucher_credit,coalesce(v.points,0) points_credit
 from reward_settlement s
 left join (select order_id,sum(amount) refunded from reward_transaction where payment_id is not null group by order_id) r
 on r.order_id=s.order_id
 left join (select d.order_id,sum(d.restored) restored,sum(case when c.credit_type is not null then d.contribution else 0 end) vouchers,
 sum(case when c.source like 'checkout:%' then d.contribution else 0 end) points
 from reward_redemption d join reward_coupon c on c.code=d.code where d.released_at is null group by d.order_id) v
 on v.order_id=s.order_id;

alter table reward add column offering varchar(12) default 'PHYSICAL' not null check(offering in ('PHYSICAL','SERVICE','EVENT'));
alter table reward add column event_id bigint references business_event(id);
alter table reward add constraint ck_reward_offering check(
 (offering='PHYSICAL' and event_id is null) or
 (offering='SERVICE' and event_id is null and stock_id is null) or
 (offering='EVENT' and product_id is null and stock_id is null));
