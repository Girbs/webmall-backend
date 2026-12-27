# Product configurations and inventory

## Coordinated release

V39 changes the operational column name from product_id to variant_id. An old backend cannot run against that schema. Schedule a maintenance window. Back up PostgreSQL and rehearse a restore on a staging copy first. Stop writes and drain all previous backend replicas, including background workers. Start one new backend to run Flyway V39 and V40 before scaling out. Deploy both frontends and refresh old clients before reopening writes. Do not use an overlapping rolling deployment. A rollback before reopening requires restoring the pre-migration database and prior application versions together.

V39 assigns each existing product a default variant with the original numeric identifier, SKU and barcode. Its effective price inherits the product price. The migration validates the new foreign keys before dropping the old ones. Original receipt, snapshot, count, transfer, adjustment, order and shipment IDs stay intact. Reservations continue to use the same order lines and lot_outflow. V40 adds PostgreSQL ownership checks on receipt, order and count lines. Apply both with the application schema owner. No new AWS resources or secrets.

Compare these totals with the pre-release database before resuming writes.

```sql
select company_id, branch_id, count(*), sum(quantity_received), sum(quantity_received*unit_cost)
from reception_line group by company_id, branch_id;
select company_id, count(*), sum(quantity), sum(line_total) from order_line group by company_id;
select company_id, count(*), sum(quantity*unit_cost) from inventory_snapshot_line group by company_id;
select company_id, count(*), count(counted_quantity), sum(system_quantity), sum(counted_quantity)
from stock_count_item group by company_id;
```

This post-release check must return zero.

```sql
select count(*) from product p left join product_variant v on v.product_id=p.id and v.id=p.id
where v.id is null or v.sku<>p.sku;
```

## Merchant workflow

Create a product normally for quantity-only inventory. Choose **This product has variations** to open the settings on its detail page after creation. Specify axes and comma-separated values, generate combinations, exclude unwanted rows, check SKUs, and save before receiving stock. Leave a price blank to inherit the product price. A saved configuration can be deactivated. Its original attributes stay fixed so received stock cannot be renamed into another configuration. Shared specifications can be overridden by name. In the gallery, assign each photo to all options, one attribute value or one exact configuration.

Select tracking before creating a reception. LOT requires a lot number and accepts an expiry. SERIAL requires one unit per purchase line and a unique identifier per company. Transfers retain the original identifier. Posting reserves that identifier permanently, including after cancellation. Tracked surplus needs an identified reception. Count deficits use the existing FIFO adjustment process. Counts remain per configuration, not a scan-by-serial reconciliation. A product with receipts cannot be converted to a different tracking mode or from simple to varied without an inventory transition. Limits are six axes, 200 combinations and 60 specifications per scope.

## API compatibility

Under /webmall/api/v1/merchants/me, GET /products continues to list parents. GET /product-options provides operational items, GET /product-attributes supplies the company dictionary, GET and PUT /products/{id}/configurations read and replace versioned settings. PUT /products/{id}/images/{imageId}/scope takes either variantId, valueId, or neither for a general photo.

Existing operational DTOs retain the productId field name. Its value is the sellable variant ID from /product-options. Simple products retain the parent ID. IDs above or equal to 1000000000000 are reserved for explicit configurations. Clients must preserve 64-bit identifiers within JavaScript's safe integer range. Marketplace listings and wishlists use parent IDs. Detail responses include variants, specifications and matching image URLs. The shopping bag checks exact configuration IDs through /marketplace/items before checkout.

Smoke-test a legacy product, two sizes sharing one color photo, a second company with no access, an unavailable configuration and a split purchase. Check the branch ledger, snapshot, count, bag and fulfillment after each movement.
