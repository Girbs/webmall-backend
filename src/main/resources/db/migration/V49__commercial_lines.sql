alter table product add column product_type varchar(12) default 'PHYSICAL' not null check(product_type in ('PHYSICAL','SERVICE','DIGITAL'));
alter table product add column pricing_model varchar(12) default 'UNIT' not null check(pricing_model in ('UNIT','FIXED','HOURLY','DAILY','QUOTE'));
alter table product add column internal_service boolean default false not null;
alter table product add check(not internal_service or (product_type='SERVICE' and not online and not in_store));
alter table product add column booking_required boolean default false not null;
alter table product add constraint uq_product_kind unique(id,company_id,product_type);
alter table order_line add column product_type varchar(12) default 'PHYSICAL' not null;
alter table order_line add column catalog_product_id bigint;
alter table order_line add column commercial_description varchar(500);
update order_line set catalog_product_id=(select product_id from product_variant where id=order_line.variant_id);
alter table order_line alter column catalog_product_id set not null;
alter table order_line add foreign key(catalog_product_id,variant_id) references product_variant(product_id,id);
alter table order_line add foreign key(catalog_product_id,company_id,product_type) references product(id,company_id,product_type);
alter table order_line alter column stock_id drop not null;
alter table order_line add check ((product_type='PHYSICAL')=(stock_id is not null));
alter table sales_order add column order_type varchar(12) default 'SALE' not null check(order_type in ('SALE','SERVICE','BOOKING','RENTAL','MIXED'));
alter table sales_order drop constraint ck_checkout_address;
alter table sales_order add constraint ck_checkout_address check (
 (checkout_key is null and customer_id is not null and (customer_address_id is not null or group_reference is not null)
  and ship_recipient is not null and ship_line1 is not null and ship_city is not null
  and ship_postal_code is not null and ship_country is not null)
 or (checkout_key is not null and customer_address_id is null
  and ship_recipient is null and ship_line1 is null and ship_city is null
  and ship_postal_code is null and ship_country is null)
 or (order_type in ('SERVICE','BOOKING','MIXED') and customer_id is not null and checkout_key is null and customer_address_id is null));
alter table order_activity add column document_snapshot text;
alter table sales_order add column quote_revision integer default 0 not null;
alter table sales_order add column scheduled boolean default false not null;
alter table sales_order add column quoted_at timestamp with time zone;
alter table sales_order add column valid_until timestamp with time zone;
alter table sales_order add column accepted_at timestamp with time zone;
alter table sales_order add column terms varchar(2000);
alter table sales_order add column deposit numeric(19,4) default 0 not null check(deposit>=0);
