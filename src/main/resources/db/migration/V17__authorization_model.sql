-- Aligns identity, branch and authorization with the approved model. Data is migrated, never recreated:
--   * app_user: full_name is split into first_name / last_name (at the first space); phone, identity provider id and
--     status are added. Ids and e-mails are untouched.
--   * branch: type values are renamed (BRANCH->OFFICE, STORE->RETAIL_STORE), the default branch becomes HEADQUARTERS,
--     active(boolean) becomes status, and the parent hierarchy (not part of the approved model) is dropped.
--   * permission / permission_set: code becomes developer_name / name; sets get ownership scope, audience and label.
--   * Employee authority moves from company_user.permission_set_id to user_branch.role_id: every existing MANAGER or
--     STAFF membership gets the company roles "Manager" / "Staff" (bundling the same global permission set it had);
--     company_user.permission_set_id stays only for the company owner. company_user.token is NOT touched.
-- Portable SQL: PostgreSQL and H2 (PostgreSQL mode).

-- ---- User --------------------------------------------------------------------------------------------------------
alter table app_user add column first_name varchar(75);
alter table app_user add column last_name varchar(75);
alter table app_user add column phone varchar(40);
alter table app_user add column identity_provider_id varchar(120);
alter table app_user add column status varchar(10) not null default 'ACTIVE';

update app_user set
    first_name = case when position(' ' in full_name) > 0
                      then substring(full_name, 1, position(' ' in full_name) - 1) else full_name end,
    last_name = case when position(' ' in full_name) > 0
                     then trim(substring(full_name, position(' ' in full_name) + 1)) else null end;

alter table app_user alter column first_name set not null;
alter table app_user drop column full_name;
alter table app_user add constraint ck_app_user_status check (status in ('ACTIVE', 'INACTIVE'));
-- NULLs are allowed many times; a provider id identifies one user only.
create unique index uq_app_user_identity_provider on app_user (identity_provider_id);

-- ---- Branch ------------------------------------------------------------------------------------------------------
alter table branch drop constraint ck_branch_root;
alter table branch drop constraint ck_branch_not_own_parent;
alter table branch drop constraint fk_branch_parent;
drop index if exists idx_branch_parent;
alter table branch drop column parent_id;

alter table branch drop constraint ck_branch_type;
alter table branch alter column branch_type set data type varchar(25);
update branch set branch_type = 'RETAIL_STORE' where branch_type = 'STORE';
update branch set branch_type = 'HEADQUARTERS' where branch_type = 'BRANCH' and is_default = true;
update branch set branch_type = 'OFFICE' where branch_type = 'BRANCH';
alter table branch add constraint ck_branch_type check (branch_type in
    ('HEADQUARTERS', 'OFFICE', 'WAREHOUSE', 'RETAIL_STORE', 'DISTRIBUTION_CENTER', 'FULFILLMENT_CENTER', 'PICKUP_POINT'));

alter table branch add column status varchar(10) not null default 'ACTIVE';
update branch set status = 'INACTIVE' where active = false;
alter table branch drop column active;
alter table branch add constraint ck_branch_status check (status in ('ACTIVE', 'INACTIVE'));

-- ---- Permission --------------------------------------------------------------------------------------------------
alter table permission rename column code to developer_name;
alter table permission rename constraint uq_permission_code to uq_permission_developer_name;
alter table permission add column label varchar(120);
update permission set label = description;
alter table permission alter column label set not null;
alter table permission add column type varchar(10) not null default 'MERCHANT';
alter table permission add column status varchar(10) not null default 'ACTIVE';
alter table permission add constraint ck_permission_type check (type in ('MERCHANT', 'CUSTOMER'));
alter table permission add constraint ck_permission_status check (status in ('ACTIVE', 'INACTIVE'));

-- ---- PermissionSet -----------------------------------------------------------------------------------------------
alter table permission_set rename column name to label;
alter table permission_set rename column code to name;
alter table permission_set drop constraint uq_permission_set_code;
alter table permission_set add column company_id bigint;
alter table permission_set add column is_custom boolean not null default false;
alter table permission_set add column audience varchar(15) not null default 'MERCHANT';
alter table permission_set add column status varchar(10) not null default 'ACTIVE';
update permission_set set audience = 'CUSTOMER' where name = 'STANDARD_CUSTOMER';
update permission_set set audience = 'COMPANY_OWNER' where name = 'STANDARD_COMPANY_OWNER';
alter table permission_set add constraint fk_permission_set_company foreign key (company_id) references company (id);
alter table permission_set add constraint ck_permission_set_scope
    check ((is_custom = false and company_id is null) or (is_custom = true and company_id is not null));
alter table permission_set add constraint ck_permission_set_audience
    check (audience in ('CUSTOMER', 'COMPANY_OWNER', 'MERCHANT'));
alter table permission_set add constraint ck_permission_set_custom_audience check (is_custom = false or audience = 'MERCHANT');
alter table permission_set add constraint ck_permission_set_status check (status in ('ACTIVE', 'INACTIVE'));
-- Custom names are unique per company. Global names (company_id null) cannot be covered by a portable unique
-- constraint (NULLs are distinct, H2 has no partial indexes); only migrations create global sets, by name.
alter table permission_set add constraint uq_permission_set_name unique (company_id, name);
create index idx_permission_set_company on permission_set (company_id);


-- ---- Role --------------------------------------------------------------------------------------------------------
alter table role add column status varchar(10) not null default 'ACTIVE';
alter table role add constraint ck_role_status check (status in ('ACTIVE', 'INACTIVE'));
-- lets user_branch prove that a role belongs to the same company as the membership and the branch
alter table role add constraint uq_role_id_company unique (id, company_id);

-- ---- Employee authority: UserBranch carries the Role -------------------------------------------------------------
alter table user_branch add column role_id bigint;
alter table user_branch add column status varchar(10) not null default 'ACTIVE';

insert into role (company_id, name, description, created_at, updated_at, created_by, updated_by, version)
select distinct cu.company_id, 'Manager', 'Runs the branches the person is assigned to',
       current_timestamp, current_timestamp, 'system', 'system', 0
from company_user cu join permission_set ps on ps.id = cu.permission_set_id where ps.name = 'MERCHANT_MANAGER';
insert into role (company_id, name, description, created_at, updated_at, created_by, updated_by, version)
select distinct cu.company_id, 'Staff', 'Day-to-day work in the branches the person is assigned to',
       current_timestamp, current_timestamp, 'system', 'system', 0
from company_user cu join permission_set ps on ps.id = cu.permission_set_id where ps.name = 'MERCHANT_STAFF';

insert into role_permission_set (role_id, permission_set_id, created_at, updated_at, created_by, updated_by, version)
select r.id, ps.id, current_timestamp, current_timestamp, 'system', 'system', 0
from role r join permission_set ps on ps.company_id is null
 and ps.name = case r.name when 'Manager' then 'MERCHANT_MANAGER' else 'MERCHANT_STAFF' end
where r.name in ('Manager', 'Staff');

-- Owners work in every branch through their global set, so assignments stored for an owner (or customer) membership
-- carry no authority under the new model and are removed; only MANAGER/STAFF assignments are migrated to a role.
delete from user_branch where company_user_id in (
    select cu.id from company_user cu join permission_set ps on ps.id = cu.permission_set_id
    where ps.name not in ('MERCHANT_MANAGER', 'MERCHANT_STAFF'));

update user_branch set role_id = (
    select r.id from role r
    join company_user cu on cu.id = user_branch.company_user_id
    join permission_set ps on ps.id = cu.permission_set_id
    where r.company_id = cu.company_id
      and r.name = case ps.name when 'MERCHANT_MANAGER' then 'Manager' else 'Staff' end);

-- the column must accept NULL before the employee memberships stop pointing at a global set
alter table company_user alter column permission_set_id drop not null;
update company_user set permission_set_id = null where permission_set_id in
    (select id from permission_set where name in ('MERCHANT_MANAGER', 'MERCHANT_STAFF'));

alter table user_branch alter column role_id set not null;
alter table user_branch add constraint fk_user_branch_role foreign key (role_id, company_id)
    references role (id, company_id);
alter table user_branch add constraint ck_user_branch_status check (status in ('ACTIVE', 'INACTIVE'));
create index idx_user_branch_role on user_branch (role_id);


-- ---- Junction tables are written through their parents (JPA join tables), so the audit columns need defaults ----
alter table permission_set_permission alter column created_at set default current_timestamp;
alter table permission_set_permission alter column updated_at set default current_timestamp;
alter table role_permission_set alter column created_at set default current_timestamp;
alter table role_permission_set alter column updated_at set default current_timestamp;

-- ---- Authorization management permissions (owner only by default; owners may bundle them into custom sets) ----
insert into permission (developer_name, label, module, description, type, status, created_at, updated_at, created_by, updated_by, version) values
    ('ROLE_MANAGE', 'Manage roles', 'user', 'Create, edit and deactivate the roles of the company', 'MERCHANT', 'ACTIVE', current_timestamp, current_timestamp, 'system', 'system', 0),
    ('PERMISSION_SET_MANAGE', 'Manage permission sets', 'user', 'Create, edit and deactivate the custom permission sets of the company', 'MERCHANT', 'ACTIVE', current_timestamp, current_timestamp, 'system', 'system', 0);

insert into permission_set_permission (permission_set_id, permission_id, created_at, updated_at, created_by, updated_by, version)
select ps.id, p.id, current_timestamp, current_timestamp, 'system', 'system', 0
from permission_set ps cross join permission p
where ps.name = 'STANDARD_COMPANY_OWNER' and p.developer_name in ('ROLE_MANAGE', 'PERMISSION_SET_MANAGE');
