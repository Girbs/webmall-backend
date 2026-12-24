alter table sales_order alter column customer_id drop not null;
alter table sales_order alter column customer_address_id drop not null;
alter table sales_order alter column ship_recipient drop not null;
alter table sales_order alter column ship_line1 drop not null;
alter table sales_order alter column ship_city drop not null;
alter table sales_order alter column ship_postal_code drop not null;
alter table sales_order alter column ship_country drop not null;
alter table payment alter column customer_id drop not null;
alter table sales_order add column checkout_key varchar(60);
alter table sales_order add constraint uq_checkout unique (company_id, branch_id, checkout_key);
alter table sales_order add constraint ck_checkout_address check (
    (checkout_key is null and customer_id is not null and customer_address_id is not null
     and ship_recipient is not null and ship_line1 is not null and ship_city is not null
     and ship_postal_code is not null and ship_country is not null)
    or (checkout_key is not null and customer_id is null and customer_address_id is null
        and ship_recipient is null and ship_line1 is null and ship_city is null
        and ship_postal_code is null and ship_country is null)
);
