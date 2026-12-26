-- One pending notification per marketplace order. No customer data is copied.
create table seller_order_mail (
    order_id bigint primary key references sales_order(id) on delete cascade,
    attempts integer not null default 0,
    due_at timestamp with time zone not null default current_timestamp
);
create index ix_seller_order_mail_due on seller_order_mail(due_at);
