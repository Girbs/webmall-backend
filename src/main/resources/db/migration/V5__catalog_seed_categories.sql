-- Starter global category tree (platform reference data). Merchants pick a leaf category; a missing one is requested.
-- Platform admins will manage the tree in a later phase; this seed makes the catalog usable immediately.
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) values
    (null, 'Electronics', 'electronics', 0, true, current_timestamp, current_timestamp, 'system', 'system', 0),
    (null, 'Fashion', 'fashion', 10, true, current_timestamp, current_timestamp, 'system', 'system', 0),
    (null, 'Home & Garden', 'home-garden', 20, true, current_timestamp, current_timestamp, 'system', 'system', 0),
    (null, 'Beauty & Health', 'beauty-health', 30, true, current_timestamp, current_timestamp, 'system', 'system', 0),
    (null, 'Food & Grocery', 'food-grocery', 40, true, current_timestamp, current_timestamp, 'system', 'system', 0),
    (null, 'Sports & Outdoors', 'sports-outdoors', 50, true, current_timestamp, current_timestamp, 'system', 'system', 0);

-- Electronics
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Phones & Tablets', 'electronics-phones-tablets', 0, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'electronics';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Computers', 'electronics-computers', 10, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'electronics';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Audio & Video', 'electronics-audio-video', 20, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'electronics';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Accessories', 'electronics-accessories', 30, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'electronics';

-- Fashion
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Men', 'fashion-men', 0, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'fashion';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Women', 'fashion-women', 10, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'fashion';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Kids', 'fashion-kids', 20, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'fashion';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Shoes & Bags', 'fashion-shoes-bags', 30, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'fashion';

-- Home & Garden
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Furniture', 'home-garden-furniture', 0, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'home-garden';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Kitchen & Dining', 'home-garden-kitchen-dining', 10, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'home-garden';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Decor', 'home-garden-decor', 20, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'home-garden';

-- Beauty & Health
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Skin care', 'beauty-health-skin-care', 0, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'beauty-health';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Hair care', 'beauty-health-hair-care', 10, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'beauty-health';

-- Food & Grocery
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Pantry', 'food-grocery-pantry', 0, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'food-grocery';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Drinks', 'food-grocery-drinks', 10, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'food-grocery';

-- Sports & Outdoors
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Fitness', 'sports-outdoors-fitness', 0, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'sports-outdoors';
insert into catalog_category (parent_id, name, slug, sort_order, active, created_at, updated_at, created_by, updated_by, version) select id, 'Camping & Hiking', 'sports-outdoors-camping-hiking', 10, true, current_timestamp, current_timestamp, 'system', 'system', 0 from catalog_category where slug = 'sports-outdoors';

