-- Keep photo bytes out of ordinary company and product lookups.
alter table company add column banner_key varchar(36);
create table company_banner (
    company_id bigint primary key references company(id) on delete cascade,
    photo bytea not null
);
