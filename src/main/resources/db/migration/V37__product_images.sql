-- Pending grants and retired objects have no position. Only positioned images are visible.
create table product_image (
    id varchar(36) primary key,
    product_id bigint not null references product(id),
    requested_by bigint not null,
    object_key varchar(200) not null unique,
    source_type varchar(32) not null,
    source_size integer not null,
    replace_id varchar(36),
    expires_at timestamp with time zone,
    sort_order integer,
    width integer,
    height integer,
    size_bytes integer,
    check ((sort_order is null and expires_at is not null) or
           (sort_order is not null and sort_order >= 0 and expires_at is null and size_bytes is not null))
);
create index product_image_list on product_image(product_id, sort_order);
create index product_image_cleanup on product_image(expires_at);
