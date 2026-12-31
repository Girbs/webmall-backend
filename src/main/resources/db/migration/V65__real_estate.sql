-- Real Estate: a property is a product of type PROPERTY (company, name, description, price, category, media and
-- audit are inherited). Only what a product cannot hold lives in property_detail.
insert into license(code,name,description,features) values
('REALESTATE','Real estate','Advertise properties and recommend them to customers', JSON '["REALESTATE"]');

insert into permission (developer_name, label, module, description, type, status, created_at, updated_at, created_by, updated_by, version) values
    ('PROPERTY_VIEW', 'View properties', 'realestate', 'See property listings and inquiries', 'MERCHANT', 'ACTIVE', current_timestamp, current_timestamp, 'system', 'system', 0),
    ('PROPERTY_MANAGE', 'Manage properties', 'realestate', 'Create, publish and recommend properties and answer inquiries', 'MERCHANT', 'ACTIVE', current_timestamp, current_timestamp, 'system', 'system', 0);

-- Only the owner set carries the real estate permissions, so roles built from the shared Manager and Staff sets keep
-- working for companies without the license. An owner grants brokers access through a custom permission set.
insert into permission_set_permission (permission_set_id, permission_id, created_at, updated_at, created_by, updated_by, version)
select ps.id, p.id, current_timestamp, current_timestamp, 'system', 'system', 0
from permission_set ps join permission p on 1 = 1
where ps.company_id is null and ps.name = 'STANDARD_COMPANY_OWNER' and p.developer_name in ('PROPERTY_VIEW','PROPERTY_MANAGE');

-- Property categories live in the shared category tree: three groups, then the property types.
insert into product_category(category_type,name,slug,sort_order,created_at,updated_at) values
('PROPERTY','Residential','property-residential',1,current_timestamp,current_timestamp),
('PROPERTY','Commercial','property-commercial',2,current_timestamp,current_timestamp),
('PROPERTY','Land','property-land',3,current_timestamp,current_timestamp);

insert into product_category(category_type,parent_id,name,slug,sort_order,created_at,updated_at)
select 'PROPERTY',g.id,t.name,t.slug,t.sort_order,current_timestamp,current_timestamp
from product_category g join (values
 ('property-residential','Single-family house','property-house',1),
 ('property-residential','Apartment','property-apartment',2),
 ('property-residential','Condominium','property-condominium',3),
 ('property-residential','Duplex','property-duplex',4),
 ('property-residential','Triplex','property-triplex',5),
 ('property-residential','Multi-family property','property-multifamily',6),
 ('property-residential','Townhouse','property-townhouse',7),
 ('property-residential','Villa','property-villa',8),
 ('property-residential','Residential building','property-residential-building',9),
 ('property-commercial','Office','property-office',1),
 ('property-commercial','Retail space','property-retail',2),
 ('property-commercial','Commercial building','property-commercial-building',3),
 ('property-commercial','Warehouse','property-warehouse',4),
 ('property-commercial','Industrial property','property-industrial',5),
 ('property-commercial','Mixed-use building','property-mixed-use',6),
 ('property-commercial','Hotel and hospitality property','property-hospitality',7),
 ('property-land','Residential land','property-land-residential',1),
 ('property-land','Commercial land','property-land-commercial',2),
 ('property-land','Agricultural land','property-land-agricultural',3),
 ('property-land','Industrial land','property-land-industrial',4),
 ('property-land','Development land','property-land-development',5),
 ('property-land','Vacant land','property-land-vacant',6)
) as t(parent_slug,name,slug,sort_order) on t.parent_slug=g.slug;

-- A property never takes part in stock, bags or orders: no variant, no lots, never online or in store.
alter table product add constraint ck_property_product check (product_type<>'PROPERTY'
 or (not online and not in_store and not internal_service and not booking_required and not varied));
alter table product add constraint ck_property_category_type check ((product_type='PROPERTY')=(category_type='PROPERTY'));
