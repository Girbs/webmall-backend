-- Reception items carry a unit of measure. ADDITIVE ONLY: every existing product and reception line becomes 'UNIT'.
-- Portable SQL: PostgreSQL and H2 (PostgreSQL mode).
alter table catalog_product add column unit_of_measure varchar(10) not null default 'UNIT';
alter table catalog_product add constraint ck_catalog_product_uom check (unit_of_measure in
    ('UNIT', 'PAIR', 'DOZEN', 'PACK', 'BOX', 'KG', 'G', 'L', 'ML', 'M'));

-- The line keeps its own copy, so a quantity keeps its meaning if the product is changed afterwards.
alter table reception_line add column unit_of_measure varchar(10) not null default 'UNIT';
alter table reception_line add constraint ck_reception_line_uom check (unit_of_measure in
    ('UNIT', 'PAIR', 'DOZEN', 'PACK', 'BOX', 'KG', 'G', 'L', 'ML', 'M'));
