-- Terminology of the approved model: Merchant -> Company, Location -> Branch.
-- RENAMES ONLY: no column is dropped and no row is touched, so every id (Salesforce stores companyId and userId)
-- and every value survives. Constraint and index names follow the new table names.
-- Not renamed here, on purpose: the branch-type values and parent_id (their place in the approved model is still
-- to be decided), identity_user and identity_user_location (restructured by V16), catalog_category (later), and the
-- auto-named primary keys (merchant_pkey, location_pkey), whose names differ between PostgreSQL and H2.
-- Portable SQL: PostgreSQL and H2 (PostgreSQL mode).

-- ---- Company (was merchant) -------------------------------------------------------------------------------------
alter table merchant rename to company;
alter table company rename constraint uq_merchant_storefront_slug to uq_company_storefront_slug;
alter table company rename constraint ck_merchant_type to ck_company_type;
alter table company rename constraint ck_merchant_status to ck_company_status;
alter table company rename constraint ck_merchant_tax_rate to ck_company_tax_rate;
alter table company rename constraint ck_merchant_channel to ck_company_channel;

-- ---- Branch (was location) --------------------------------------------------------------------------------------
alter table location rename to branch;
alter table branch rename column merchant_id to company_id;
alter table branch rename column location_type to branch_type;
alter table branch rename constraint fk_location_merchant to fk_branch_company;
alter table branch rename constraint fk_location_parent to fk_branch_parent;
alter table branch rename constraint uq_location_code to uq_branch_code;
alter table branch rename constraint ck_location_type to ck_branch_type;
alter table branch rename constraint ck_location_branch_root to ck_branch_root;
alter table branch rename constraint ck_location_not_own_parent to ck_branch_not_own_parent;
alter index idx_location_merchant rename to idx_branch_company;
alter index idx_location_parent rename to idx_branch_parent;

alter table location_operating_hours rename to branch_operating_hours;
alter table branch_operating_hours rename column location_id to branch_id;
alter table branch_operating_hours rename constraint pk_location_operating_hours to pk_branch_operating_hours;
alter table branch_operating_hours rename constraint fk_location_hours_location to fk_branch_hours_branch;
alter table branch_operating_hours rename constraint ck_location_hours_day to ck_branch_hours_day;
alter table branch_operating_hours rename constraint ck_location_hours_range to ck_branch_hours_range;

-- ---- identity (renamed for consistency until V16 restructures it) -----------------------------------------------
alter table identity_user rename column merchant_id to company_id;
alter table identity_user rename constraint fk_identity_user_merchant to fk_identity_user_company;
alter index idx_identity_user_merchant rename to idx_identity_user_company;

alter table identity_user_location rename to identity_user_branch;
alter table identity_user_branch rename column location_id to branch_id;
alter table identity_user_branch rename constraint pk_identity_user_location to pk_identity_user_branch;
alter table identity_user_branch rename constraint fk_identity_ul_user to fk_identity_ub_user;
alter table identity_user_branch rename constraint fk_identity_ul_location to fk_identity_ub_branch;

-- ---- document numbers are per company ---------------------------------------------------------------------------
alter table document_sequence rename column merchant_id to company_id;
alter table document_sequence rename constraint fk_document_sequence_merchant to fk_document_sequence_company;
