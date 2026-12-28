alter table product_category add column category_type varchar(12) default 'PRODUCT' not null
 check(category_type in ('PRODUCT','BUSINESS','EVENT'));
alter table product_category add constraint uq_category_type unique(id,category_type);
alter table product_category add foreign key(parent_id,category_type) references product_category(id,category_type);
alter table product add column category_type varchar(12) default 'PRODUCT' not null check(category_type='PRODUCT');
alter table product add foreign key(category_id,category_type) references product_category(id,category_type);
create table company_category (
 company_id bigint not null references company(id),
 category_id bigint not null,
 category_type varchar(12) default 'BUSINESS' not null check(category_type='BUSINESS'),
 is_primary boolean not null,
 primary_slot integer,
 check ((is_primary and primary_slot is not null and primary_slot=1) or (not is_primary and primary_slot is null)),
 unique(company_id,primary_slot),
 primary key(company_id,category_id),
 foreign key(category_id,category_type) references product_category(id,category_type)
);
insert into product_category(category_type,name,slug,created_at,updated_at) values
('BUSINESS','Entertainment','business-entertainment',current_timestamp,current_timestamp),
('BUSINESS','Music','business-music',current_timestamp,current_timestamp),
('BUSINESS','Education','business-education',current_timestamp,current_timestamp),
('BUSINESS','Retail','business-retail',current_timestamp,current_timestamp),
('BUSINESS','Restaurant','business-restaurant',current_timestamp,current_timestamp),
('BUSINESS','Wholesale','business-wholesale',current_timestamp,current_timestamp),
('BUSINESS','Services','business-services',current_timestamp,current_timestamp),
('BUSINESS','Events','business-events',current_timestamp,current_timestamp),
('BUSINESS','Mixed','business-mixed',current_timestamp,current_timestamp);
insert into company_category(company_id,category_id,is_primary,primary_slot)
select c.id,k.id,true,1 from company c join product_category k on k.slug=concat('business-',lower(c.business_category));
