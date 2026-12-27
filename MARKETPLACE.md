# Webmall Marketplace rollout

Deploy the backend first. Back up and rehearse V30 on a PostgreSQL staging copy before deploying the portal and storefront. The migration adds product channel flags, one optional image URL, customer verification and consent timestamps, a unique digest index and the non-materialized lot_outflow view. There is no second inventory balance. Existing products start in-store only. Review these defaults with merchants before enabling Online.

## Configuration

- Use the postgres profile, with mock auth and seed data disabled. Keep the backend behind a trusted HTTPS ingress. Strip untrusted forwarding headers at the edge and set SERVER_FORWARD_HEADERS_STRATEGY=framework when TLS terminates there.
- Set WEBMALL_MARKETPLACE_ORIGIN to the public HTTPS storefront origin without a path. Keep WEBMALL_PORTAL_ORIGIN set to the separate merchant site. Both hosts should proxy their own API requests to Spring. Use BACKEND_UPSTREAM for the storefront nginx proxy. Supply REACT_APP_MERCHANT_URL when building the storefront image.
- Keep the existing WEBMALL_MAIL_PROVIDER=resend, WEBMALL_RESEND_API_KEY and WEBMALL_RECOVERY_FROM on the backend. Use an authorized sender and disable click tracking for account links. Verify delivery and link routing with a controlled recipient. Keep passwords, request bodies, cookies and mail bodies out of tracing.
- Sessions, throttling and the bounded email queue are process-local. Use one backend replica for this configuration. For scale-out, share session and rate-limit state, enforce per-client limits at the ingress, and arrange durable delivery with retries. A restart signs users out and can drop queued mail. Customers can request replacement links.
- Review the storefront terms with the business before accepting registrations. Existing customer profiles without verified local credentials are never claimed by email match. Handle those separately through verified identity recovery.

## API under /webmall/api/v1

- Existing merchant POST /merchants/me/products and PUT /merchants/me/products/{id} accept online and inStore booleans and an optional HTTPS imageUrl. Updates require the current version.
- Public GET /marketplace/products accepts q, category, merchant (slug), currency, min, max, sort (new, name, low, high), page (zero based), size (1–60). Returns items and more. Price bounds use the listing currency. Sorting by price groups currencies first. GET /marketplace/filters returns available merchant/category/currency combinations. GET /marketplace/products/{id} returns 404 for unavailable products.
- GET /marketplace/sellers accepts q, city, page and size. GET /marketplace/sellers/{slug} returns the public seller profile. Active online sellers appear independently of stock. Only a published profile exposes the custom slug, logo, website, tagline and description. Other sellers use a generated seller route and basic business identification. The public location is limited to country and active retail-store cities.
- Enable online sales, activate the product and check Online. Custom storefront publication is optional. Unpublishing the storefront hides its branding. Disable Online on the product to withdraw a listing or disable online sales for the company to remove all listings. A positive sale price and positive sellable stock are required. Only posted lots in active branches without an open count qualify. Availability subtracts uncancelled orders including reservations, uncancelled outbound transfers and deficit adjustments once. One listing per product in its own selling unit. No currency or unit conversion.
- Customer POST /customers/register takes firstName, lastName, email, password and acceptTerms=true. POST /customers/resend and /customers/forgot-password take email. All three return 202 for eligible and duplicate or unknown identities with valid input. Registration cannot attach to existing identities.
- POST /customers/verify takes token and the signup password. POST /customers/reset-password takes token and the new password. Links carry a fragment removed before the router starts. Only a successful submission consumes the hashed single-use credential. Verification expires after 24 hours and reset after 30 minutes.
- POST /customers/login takes email and password and rotates the secure HTTP-only session. Idle timeout is 15 minutes and absolute lifetime is 8 hours. POST /customers/logout invalidates it. GET /customers/me returns the current profile. PUT /customers/me takes fullName, phone and version. POST /customers/me/password takes current and password. Changing credentials invalidates earlier sessions.

## Storefront checkout

- GET /marketplace/items?ids=1,2 returns only currently eligible public listings, up to 100 requested IDs. Filters include parentCategory. A category search also includes immediate children. GET /marketplace/sitemap.xml uses WEBMALL_MARKETPLACE_ORIGIN.
- Authenticated POST /customers/me/orders/quote accepts a basket with merchant (published slug), addressId and lines containing productId and quantity. Returns currency, subtotal, tax, total and pricesIncludeTax. No stock is reserved.
- Authenticated POST /customers/me/orders/confirm accepts basket, clientReference, currency and total. Reuse the client reference when retrying the same order. The existing customer placement service checks ownership and sellable inventory. A currency or total mismatch rolls back placement. Payment is separate.
- Build the storefront with REACT_APP_SALESFORCE_PRODUCTION_ORG_ID set to the public production Web-to-Lead organization ID and REACT_APP_MERCHANT_URL pointing to the merchant portal. See corporatewebsite/MARKETPLACE.md for deployment checks.

## Seller fulfillment and order support (V36)

Deploy the backend with Flyway enabled before publishing both web clients. Check
WEBMALL_PORTAL_ORIGIN and WEBMALL_MARKETPLACE_ORIGIN point to their respective
public HTTPS sites. Order notices use the configured RecoveryMail provider and
sender. Monitor order_activity_mail and seller_order_mail for increasing attempts.
A send retry can occur after an interrupted delivery. Messages stay in the order
history and email links require sign-in.

- Marketplace confirmation creates one order per seller. POST /customers/me/orders/confirm-group
  takes an orders array of confirmations with one shared address. Each seller must
  fulfill its basket from one branch. The returned progress.groupReference links
  the orders. Settle each balance with its seller. No online charge is made.
- In Merchant Portal → Orders → Pickup settings, company managers can publish
  instructions for active retail stores. GET /customers/me/orders/pickup?merchant=slug
  lists these locations. Pass the selected pickupBranch in both quote and confirmation.
  A contact address is still required. Existing orders retain the original pickup instructions.
- GET and POST /{id}/activity under /customers/me/orders and /merchants/me/orders
  read history and submit actions. Customers can MESSAGE, DISPUTE or request a RETURN
  after receipt. Sellers can ACCEPT with optional expectedReady, DECLINE with a reason,
  PREPARE, mark READY, confirm COLLECT for pickup, COMPLETE, MESSAGE and RESOLVE.
  Use the shipments API for delivery. Return and dispute resolutions document the
  outcome. They do not refund payments or move stock.
- Unpaid reservation windows default to WEBMALL_ORDERS_RESPONSE=24h after placement,
  WEBMALL_ORDERS_PAYMENT=48h after acceptance and WEBMALL_ORDERS_PICKUP=72h after
  pickup readiness. The minute sweep queues a reminder within two hours of expiry.
  Any recorded receipt or shipment prevents automatic cancellation. Legacy direct
  placement, pre-migration orders and POS retain their original fulfillment flow.
