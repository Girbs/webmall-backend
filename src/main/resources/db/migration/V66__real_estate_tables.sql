-- Property-specific attributes: one optional row per product of type PROPERTY.
create table property_detail (
 product_id bigint primary key,
 company_id bigint not null,
 product_type varchar(12) default 'PROPERTY' not null check(product_type='PROPERTY'),
 transaction_type varchar(12) not null check(transaction_type in ('SALE','RENT','LEASE','SHORT_TERM','VACATION')),
 rent_period varchar(8) check(rent_period in ('NIGHT','WEEK','MONTH','YEAR')),
 price_negotiable boolean default false not null,
 availability varchar(12) default 'AVAILABLE' not null check(availability in ('AVAILABLE','RESERVED','SOLD','RENTED','UNAVAILABLE')),
 listing_status varchar(10) default 'DRAFT' not null check(listing_status in ('DRAFT','PUBLISHED','ARCHIVED','SUSPENDED')),
 published_at timestamp with time zone,
 broker_user_id bigint,
 country varchar(2) not null, region varchar(80), city varchar(80) not null, neighborhood varchar(80),
 address_line varchar(200), postal_code varchar(20), show_address boolean default false not null,
 latitude numeric(9,6) check(latitude between -90 and 90), longitude numeric(9,6) check(longitude between -180 and 180),
 bedrooms smallint check(bedrooms between 0 and 99), bathrooms numeric(3,1) check(bathrooms between 0 and 99),
 living_area numeric(12,2) check(living_area>0), land_area numeric(14,2) check(land_area>0),
 area_unit varchar(4) default 'SQM' not null check(area_unit in ('SQM','SQFT')),
 floors smallint check(floors between 0 and 200), parking smallint check(parking between 0 and 999),
 year_built smallint check(year_built between 1000 and 2200),
 furnished varchar(10) check(furnished in ('FURNISHED','PARTLY','UNFURNISHED')),
 condition_state varchar(12) check(condition_state in ('NEW','EXCELLENT','GOOD','TO_RENOVATE')),
 available_from date, annual_tax numeric(14,2) check(annual_tax>=0), monthly_fees numeric(14,2) check(monthly_fees>=0),
 video_url varchar(500), tour_url varchar(500),
 check((latitude is null)=(longitude is null)),
 check(transaction_type='SALE' or rent_period is not null),
 check(listing_status<>'PUBLISHED' or published_at is not null),
 foreign key(product_id,company_id,product_type) references product(id,company_id,product_type),
 foreign key(broker_user_id,company_id) references company_user(user_id,company_id)
);
create index property_search on property_detail(listing_status,transaction_type,country,city);
create index property_by_company on property_detail(company_id,listing_status);
create index property_by_broker on property_detail(broker_user_id);
create index property_geo on property_detail(latitude,longitude);

create table property_amenity (
 product_id bigint not null references property_detail(product_id),
 amenity varchar(30) not null check(amenity in ('POOL','GARAGE','GARDEN','BALCONY','ELEVATOR','AIR_CONDITIONING','HEATING',
   'FIREPLACE','SECURITY','GYM','LAUNDRY','STORAGE','WATERFRONT','ACCESSIBLE','PETS_ALLOWED','INTERNET')),
 primary key(product_id,amenity)
);

-- Saved by the customer. Generic over products; the application accepts properties only for now.
create table customer_favorite (
 customer_id bigint not null references customer(id),
 product_id bigint not null references product(id),
 created_at timestamp with time zone default current_timestamp not null,
 primary key(customer_id,product_id)
);
