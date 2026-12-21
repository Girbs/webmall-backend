-- Module: identity. TEMPORARY permanent access link for partner users (experimentation phase only).
-- One opaque random token (UUID v4 text) per provisioned user; it identifies the user, hence the merchant.
-- Nullable: users created before this migration or through the team screen have no link until one is issued.
-- Replace with real authentication later; dropping this column is the only schema change that will need.
alter table identity_user add column access_token varchar(36);
create unique index uq_identity_user_access_token on identity_user (access_token);
