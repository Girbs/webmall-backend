-- Removes the pre-architecture "company / branche / product / inventory" prototype. Those tables were created by
-- Hibernate (ddl-auto=update), never by Flyway, and their names clash with the approved Company and Product entities.
-- The owner confirmed there is no data worth keeping. Only these six legacy tables are touched; every Flyway-managed
-- table (merchant, location, identity_user, catalog_*, ...) is kept and migrated by the following scripts.
-- Dependency order: inventory -> receiving_order / product -> product_category / branche -> company.
drop table if exists inventory;
drop table if exists receiving_order;
drop table if exists product;
drop table if exists product_category;
drop table if exists branche;
drop table if exists company;
