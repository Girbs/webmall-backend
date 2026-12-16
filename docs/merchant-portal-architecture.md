# Merchant Portal backend - architecture decisions

Status: Phase 0-2 delivered (shared kernel, merchant, location, identity, catalog), plus stock, receiving and orders (ADR-8 to ADR-11). Later modules follow the same rules.

## ADR-1 Modular monolith, inside the existing Spring Boot app
New modules live beside the legacy `company` / `inventory` packages as `com.webmall.<module>`; the legacy code and its
endpoints are untouched. Per module: `api` (DTOs, events, facade interfaces - the only package others may use),
`domain`, `repository`, `service`, `web`. Cross-module calls go through `api` types
(`LocationLookup`) or Spring application events (`MerchantRegisteredEvent`), never another module's entities or repositories.
Cross-module references are plain ids (`merchant_id`, `location_id`), not JPA relations.

## ADR-2 Tenant isolation comes from the server
Every merchant-owned row carries `merchant_id`. The caller's merchant, role and location scope are held in
`MerchantContext`, set per request by `MerchantContextInterceptor` from a `MerchantContextResolver`. Endpoints live under
`/webmall/api/v1/merchants/me/**`; no merchant id is ever taken from a URL, body or query. Repositories expose only
tenant-scoped finders. Another merchant's record answers 404, not 403.

## ADR-3 Mock authentication is development-only and cannot reach production
`MockMerchantContextResolver` exists only when `webmall.security.mock-auth.enabled=true`, which only the `dev` profile
sets (`dev` is the default when no profile is given). `MockAuthGuard` aborts startup if mock auth is enabled while
`prod`, `production`, `live` or `staging` is active. With no resolver bean the merchant API answers 401.
Replacing the mock with real authentication means providing another `MerchantContextResolver`; nothing else changes.

## ADR-4 Roles are bundles of permissions
Three roles (OWNER, MANAGER, STAFF) map to a `Permission` enum in `RolePermissions`. Services check permissions through
`AccessPolicy`; MANAGER/STAFF are additionally limited to their assigned locations. Adding a role = adding one matrix entry.
The permission list for not-yet-built modules is already declared so the matrix is designed once.

## ADR-5 Flyway for new modules, Hibernate for legacy tables
Module tables are created by versioned SQL in `db/migration` (portable between PostgreSQL and H2 in PostgreSQL mode).
Legacy tables keep `ddl-auto=update`. `baseline-on-migrate` adopts existing databases (verified against a PostgreSQL
database that already held legacy data). Never edit an applied migration; add a new `V<n>__*.sql`.
Hibernate must never create or alter module tables: do not add `ddl-auto=create` to a profile.
The H2 default is now `ddl-auto=update` (was `create-drop`) so Hibernate cannot drop Flyway tables.

## ADR-6 Concurrency and money rules (for the next phases)
Entities carry `@Version`; updates also require the client's `version` to match (409 otherwise).
Stock will be held per location with `@Version` plus DB check constraints against negative stock, and an append-only
movement ledger. Money is `BigDecimal` / `numeric(19,4)` plus a currency code - never `double`.

## ADR-7 Catalog: global categories, merchant products (Phase 2)
Module `catalog`, tables prefixed `catalog_` (the legacy `Product` / `ProductCategory` tables are untouched; the new
classes are named `CatalogProduct*` because Spring bean names must not clash with the legacy `ProductController` etc.).
- The category tree is global platform reference data (no `merchant_id`). Merchants read it and file a
  `catalog_category_request`; reviewing requests needs a platform-admin role that does not exist yet, so it is not built.
- A product must use an active leaf category. It has up to 3 named options; a product without options has exactly one variant.
- A product and its variants are one aggregate: one request validates and saves both (SKU unique per merchant, option
  combinations unique, compare-at price >= price). Variants sent with an `id` are updated, the ones left out are removed.
  `CatalogProduct.touch()` makes every save (also image changes) advance the product `version`.
- `costPrice` is only returned to callers with `CATALOG_MANAGE`; callers without it must not send it back.
- Only DRAFT products are deleted; others are archived. Restoring an archived product returns it to DRAFT.
- Images are registered by https URL (max 10 per product). File upload needs persistent storage, a deployment decision for later.

## ADR-8 Stock: per-location levels with an append-only ledger (Phase 3)
Module `stock`, tables `stock_level` and `stock_movement` (Flyway V6). Classes are named `Stock*` so they cannot clash
with the legacy `Inventory*` beans.
- `stock_level` is the current quantity of one variant at one location (unique per pair). The database refuses a negative
  quantity (`check (quantity >= 0)`), so even a bug in the service cannot oversell.
- `stock_movement` is the history: every change writes one line (type, change, balance after, reason, reference, user).
  The entity is `@Immutable` and no endpoint updates or deletes lines. Both sides of a transfer share a `batch_id`.
- All quantity changes go through `StockOperations`, inside the caller's transaction, so the level and its history are
  written together or not at all. A transfer with one short line moves nothing.
- Concurrency: the row is locked with `SELECT ... FOR UPDATE` (`PESSIMISTIC_WRITE`). Rows are locked in (location, variant)
  order, so two transfers cannot deadlock. A row that does not exist yet cannot be locked, so it is first created with
  `INSERT ... ON CONFLICT DO NOTHING` and then locked; two first deliveries of the same item both succeed.
- Roles: receive and adjust need `INVENTORY_ADJUST` (staff have it); transfer, count and alert levels need
  `INVENTORY_TRANSFER` / `INVENTORY_COUNT` (manager and owner). Managers and staff only read and change stock in their
  assigned locations; a transfer needs both ends in scope. Locations must be active; archived products and inactive
  variants cannot receive stock.
- A count replaces the recorded quantity with the counted one and logs only the difference. Items left out of a count are
  not touched.
- Other modules reach stock through `StockLookup` (read) and `StockGateway` (reserve, sell, return, post goods receipts)
  and the catalog through `CatalogLookup`, never through each other's entities. See ADR-9.
- Known limit (superseded by ADR-9): the first stock table filtered and paged in memory. Filters now run in the database
  (see ADR-9); only the ordering and the page cut still run in memory over the rows that match.

## ADR-9 Receiving, weighted-average valuation, in-transit transfers (Phase 3b, Flyway V7)
Modules `receiving` (suppliers, receptions) and `stock`. `receiving` depends on `stock` only through the public
`StockGateway`; `stock` never imports `receiving` (it learns about expected units through `IncomingStockLookup`, which
`receiving` implements). Movements point back to their document with `source_type` / `source_id`.
- **Valuation: weighted average cost per variant and location.** Incoming units at cost c: new average =
  (units x average + incoming x c) / (units + incoming), computed in `StockOperations` under the same row lock as the
  quantity. Outgoing units (sale, loss, count, transfer) leave at the current average, which does not change. At zero units
  the last average is kept. Chosen because it needs one number per row and gives a stable valuation; FIFO can be added
  later because reception lines keep their own immutable unit cost (`reception_posting_line.unit_cost`).
- **Landed cost** = purchase total + expenses (transport, customs, import fees, handling, insurance, non-recoverable tax,
  other). Each expense is spread over the lines by value or by quantity; the last line takes the rounding remainder so
  shares add up exactly. The spread is over EXPECTED units, so refused or missing units never inflate the cost of the good
  ones. The unit cost of a line is fixed at its first delivery and reused for later deliveries. Expenses that belonged to
  refused or undelivered units are reported as `unabsorbedExpenses` when the reception closes.
- **Rounding:** `BigDecimal`, 4 decimals, `HALF_UP` (`shared.finance.Money`). All formulas live in `ReceptionCalculator`
  (pure functions, unit tested). The portal only shows what `POST /receptions/preview` or the reception returns.
- **Profit is a projection.** Net price = list price / (1 + rate) when prices include tax. Revenue before tax excludes tax
  collected. Gross profit = revenue before tax - landed cost; commission applies to revenue before tax, the payment fee to
  what the customer pays; margin = gross profit / revenue before tax; ROI = net contribution / landed cost. Every such
  figure is labelled "Projected" in the portal; it is not a sale.
- **Reception lifecycle:** DRAFT, PENDING, PARTIALLY_RECEIVED, RECEIVED, CANCELLED. Stock changes only when a delivery is
  confirmed. A reception is editable until its first delivery. "Close the rest" ends a partly received reception.
- **Idempotent confirmation:** the client sends an `idempotencyKey` per delivery. Under a pessimistic lock on the reception,
  the same key returns the first result without counting again; a different key can only receive what is still expected
  (over-receipt is refused); the posting, the line counters, the status and the stock movements commit together. Tests cover
  six parallel deliveries (exactly the expected ones win) and five parallel retries of one key (counted once).
- **Refused units** (damaged or wrong at the dock) are recorded on the reception and never enter stock or the average.
- **Quick receive** (`POST /stock/receipts`, unchanged contract) now creates and confirms a price-less reception, so even a
  quick receipt has a number, history and a source on its movement. Units enter at the location's average (or the variant's
  declared cost when it has no stock yet).
- **Transfers** are documents (`TRF-2026-000001`): dispatch takes units out at the source's average cost; they are in
  transit until the destination confirms (units enter at that same cost, so no value appears or vanishes) or the sender
  cancels (they return to the source). `receiveImmediately` (the default) does both in one transaction. The transfer row is
  locked, so it can be received or cancelled once.
- **Reserved units:** `stock_level.reserved_quantity` (check: reserved <= quantity). Available = on hand - reserved; the low
  and out-of-stock states are judged on available. Stock cannot be adjusted, counted or transferred below the reserved
  units. `StockGateway` exposes reserve, release, fulfil, sell and return for the Orders and POS modules; nothing calls
  them yet, so sold, reserved and returned show 0 in the portal until Orders exists.
- **Overview counters** (received, sold, damaged or lost, returned) are sums over the ledger, never separately stored
  numbers, so they cannot drift from the history. Only on hand, reserved and the average cost are stored.
- **Costs are permissioned.** `RECEPTION_MANAGE` (create, edit, cancel, close, preview, suppliers) and
  `INVENTORY_COST_VIEW` (prices, costs, expenses, valuation) go to managers and owners. Staff still confirm quantities
  (`INVENTORY_ADJUST`) but receive `null` for every cost field in stock, movement, transfer and reception responses; the
  API enforces this, not the portal.
- **Document numbers** come from `document_sequence`, one counter per merchant, type and year, incremented under a row lock.
- **Filtering:** the overview filters by location, category, product, text and status in SQL (`StockLevelRepository.filter`
  and `CatalogLookup.findVariantIds`). Ordering and the page cut still run in memory over the matches.
- Supporting documents are labelled https links (like images); uploads need storage, a deployment decision for later.
- Known limits: no inbound-return-to-supplier document; the merchant's marketplace fee model is entered per reception as
  percentages (default 0) until Finance defines it; merchant capability flags are not yet enforced by the backend.

## ADR-10 A reception is one parent with many items; its status decides what Inventory shows (Flyway V8)
A **reception** is one document for **one warehouse** (`location_id`) with many **items** (`reception_line`, one per
variant). The parent's status is the single rule for what exists in Inventory (`ReceptionStatus.showsInInventory`):

| Status | Items in Inventory |
|---|---|
| DRAFT, CANCELLED | not shown (paperwork only / dead) |
| PENDING | shown as `EXPECTED` ("Awaiting delivery") with `pending` units and the reception reference in `expectedFrom` |
| PARTIALLY_RECEIVED | received units are stock, the rest stays `pending` |
| RECEIVED | stock (closed-short units are given up and no longer pending) |

- The overview adds **transient zero rows** (never saved) for items that are expected at a location but have no stock row
  yet, so a brand-new product on a confirmed reception is visible. This supersedes the earlier limit "an item only shows at
  a location that already has a stock row". An item that is awaited and has nothing on the shelf is `EXPECTED`, not
  `OUT_OF_STOCK`; the `OUT` / `ATTENTION` filters leave it out and `INCOMING` lists it.
- `stock` still never imports `receiving`: `IncomingStockLookup.incoming(...)` (implemented by `receiving`) returns units
  and the open receptions per location and variant. `receiving` reads current availability through `StockLookup.levelsAt`.
- **Item facts.** Each reception line returns category (top level) and sub-category (the product's own), unit of measure,
  expected / received / refused / pending, on hand / reserved / available **now at the reception's warehouse**, purchase
  price, list price, tax rate and, with `INVENTORY_COST_VIEW`, this item's share of the money (purchase total, other fees,
  expected sales before tax, tax, net). The line shares sum to the reception totals.
- **Unit of measure** (`UNIT, PAIR, DOZEN, PACK, BOX, KG, G, L, ML, M`) is declared on the product (`catalog_product`,
  default `UNIT`) and copied onto each reception line, so an old document keeps its meaning if the product changes.
  Quantities stay whole numbers; "25 kg" is expressed in the unit chosen (use grams for fractions).
- **The 360 overview** of a reception uses the seller's words: total purchase cost, total other fees (per kind: transport,
  customs ...), total expected sales (before tax), total tax (collected for the state, never revenue) and total net
  (expected sales - purchase cost - other fees - commission - payment fees). Sales, tax and net are projections.
- **Transfer after receiving** is the existing transfer (`stock/transfers`), started from the reception with the warehouse
  and received quantities pre-filled. It never changes the reception.
- Migration V8 is additive; V7 is untouched.

## ADR-11 Orders: stock is promised when an order is confirmed and leaves when it is completed (Flyway V9)
Module `orders`, tables `sales_order`, `sales_order_line` and `sales_order_event`. Classes are named `SalesOrder*` because the
legacy `ReceivingOrder*` classes already use the word "order". Orders reach stock only through `StockGateway`.
- **Lifecycle:** PENDING (nothing reserved, still editable), CONFIRMED (units reserved), PACKED, COMPLETED (units left stock as
  SALE movements), CANCELLED, REFUNDED. Each step locks the order row, so a parallel double confirm or a confirm racing a cancel
  has exactly one winner. The order status and the stock change commit together or not at all.
- **Reservation:** confirming calls `reserve`, which fails the whole order when any line is short, so an order never half-reserves.
  Cancelling releases it. Completing calls `fulfilReservation`. Tests cover five orders competing for the last units (never more
  reserved than exists) and a completion racing a cancellation (stock stays consistent).
- **Refund:** only a COMPLETED order. Whether the units go back on the shelf is the caller's choice (`restock`), because a
  returned item may be damaged. A restocked unit enters at the location's average cost (`returnToStock`).
- **Money:** `shared.finance.LineAmounts` (same 4-decimal HALF_UP rules as receiving). A tax-inclusive price has its tax split
  out of the price; a tax-exclusive price has the tax added on top. The order keeps the currency, the tax mode, each line's
  price and rate, and its totals, so editing the business profile later never changes an old order. `POST /orders/preview`
  returns the figures of an unsaved form with exactly these rules, so the portal does no tax maths.
- **Prices:** a missing price or rate means the catalog price and the business default. Any other value is an override and needs
  `CATALOG_MANAGE`; a value equal to the default, or to what the order already had, is not a change, so staff can still edit the
  quantity of an order the owner priced.
- **Payment:** `UNPAID`, `PAID`, `REFUNDED`, recorded once with a method. Recording it does not move stock. Cancelling or
  refunding a paid order marks the payment refunded; moving the money itself belongs to Finance.
- **Roles and scope:** create, edit, confirm, pack, complete and pay need `ORDER_PROCESS` (staff have it); cancel needs
  `ORDER_CANCEL` and refund `ORDER_REFUND` (managers and owners). Staff and managers see and change only orders at their own
  locations; another location's or merchant's order answers 404. `OrderView.actions` tells the portal what the caller may do now.
- **Known limits:** no partial delivery, partial refund or discount codes. `DELIVERY` orders are completed by hand until the
  Delivery module owns that step. Payment is a record, not a gateway.

## Deployment note
The Docker Compose backend runs with `SPRING_PROFILES_ACTIVE=postgres` (no `dev`), so there the merchant API answers 401
until real authentication exists, and no demo data is loaded. To try the portal against Docker, add `dev` to the profiles
in a local, uncommitted override - never in the production overlay.
