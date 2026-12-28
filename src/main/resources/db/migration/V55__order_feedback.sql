alter table sales_order add column business_rating integer check(business_rating between 1 and 5);
alter table sales_order add column requested_service_id bigint references product(id);
create index rated_orders_by_company on sales_order(company_id,business_rating);
