-- Removes the prototype finance and operational tables. The owner approved their deletion: they are rebuilt later
-- under the approved model (finance as its own phase). Dropped in foreign-key order and WITHOUT "cascade", so a
-- dependency missed here fails the migration instead of silently dropping constraints.
-- Kept on purpose: merchant, location, location_operating_hours, identity_user*, catalog_category (the global category
-- tree, migrated to product_category later) and document_sequence (still used by shared/sequence).
-- Portable SQL: PostgreSQL and H2 (PostgreSQL mode).

-- finance
drop table if exists payment_allocation;
drop table if exists supplier_bill;
drop table if exists expense;
drop table if exists fin_transaction;
drop table if exists reconciliation_session;
drop table if exists expense_category;
drop table if exists financial_account;
drop table if exists journal_line;
drop table if exists journal_entry;
drop table if exists ledger_account;
drop table if exists accounting_period;

-- sales orders
drop table if exists sales_order_event;
drop table if exists sales_order_line;
drop table if exists sales_order;

-- receiving
drop table if exists reception_event;
drop table if exists reception_posting_line;
drop table if exists reception_posting;
drop table if exists reception_document;
drop table if exists reception_expense;
drop table if exists reception_line;
drop table if exists reception;

-- stock
drop table if exists stock_transfer_line;
drop table if exists stock_transfer;
drop table if exists stock_reservation;
drop table if exists stock_movement;
drop table if exists stock_level;

-- suppliers and the product catalog (catalog_category stays)
drop table if exists supplier;
drop table if exists catalog_product_image;
drop table if exists catalog_variant;
drop table if exists catalog_product;
drop table if exists catalog_category_request;
