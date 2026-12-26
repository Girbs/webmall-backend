alter table product add column online boolean not null default false;
alter table product add column in_store boolean not null default true;
alter table product add column image_url varchar(1024);
create index ix_product_public on product(online, status, company_id);
create index ix_product_lots on reception_line(product_id, branch_id);
alter table customer add column verification_hash varchar(64);
alter table customer add column verification_expires_at timestamp with time zone;
alter table customer add column verified_at timestamp with time zone;
alter table customer add column terms_accepted_at timestamp with time zone;
create unique index uq_customer_verification on customer(verification_hash);

-- Non-materialized. Both the ledger providers and the public catalog read the same movements.
create view lot_outflow as
select l.company_id, l.stock_id, l.quantity, 'ORDER' as movement
from order_line l join sales_order o on o.id=l.order_id and o.company_id=l.company_id
where o.status <> 'CANCELLED'
union all
select l.company_id, l.source_stock_id, l.quantity, 'TRANSFER'
from stock_transfer_line l join stock_transfer t on t.id=l.transfer_id and t.company_id=l.company_id
where t.status <> 'CANCELLED'
union all
select company_id, source_stock_id, quantity, 'DEFICIT' from stock_adjustment_item where kind='DEFICIT';
