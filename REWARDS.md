# Online product promotions

Online promotions cover physical products, fixed-price service purchases and paid event admissions. Existing campaigns default to physical products. Customer wallets support account-bound voucher balances and points. Merchant payment actions record external receipts and refunds.

## Deployment and verification

1. Back up the database and rehearse migrations V59 and V60 on a staging PostgreSQL copy. Deploy the backend before either frontend. Leave automatic campaigns disabled until pricing and tax reconciliation have been verified for each market.
2. In the Merchant Portal, open Marketing → Rewards as an authorized company manager. Select a posted lot of an online product. Verify its branch, currency and cost. Create a 15% combinable promotion for that lot.
3. Under Platform → Rewards create a 10% combinable marketplace promotion in the same currency. Test on isolated staging data with no other campaigns.
4. For a product priced at 1,200 with one older full-price unit and two newer promoted units, the next unit preview should show only the platform offer. Quote three units. Verify a 360 merchant reduction, subtotal 3,240, and 324 platform contribution. Verify the tax against company settings. A change to stock or price before confirmation should require another review if the payable amount changes.
5. Retry the same checkout reference. Verify one order per seller, no duplicate ledger entries, and the following invariant for each active order.

```sql
select * from reward_settlement
where payable + platform_funding <> merchant_entitlement;
```

6. Cancel an eligible order and verify offsetting REVERSAL rows linked to the original entries. Verify the cancelled order disappears from the settlement view. Pausing a campaign must retain historical amounts.

## Calculation and controls

Merchant offers reduce the line before the existing company tax calculation. Platform offers reduce customer payable after tax, calculated on discounted merchandise. Percentages compound on the remaining basis at four decimal places. Merchant offers run first, then Webmall offers. Within each owner type higher priority runs first, with ID as tie breaker. A non-combinable first match stops that line. Coupons require compatible campaigns across the checkout.

The platform configures points per currency unit. A verified customer's fully paid completed order earns whole points rounded down on payable less tax, after discounts and converted coupons. Points and voucher contributions reduce the earning basis. The current order model has no distinct shipping allocation. A void reverses purchase points once. Spent points require review and can prevent a void. Test the void and subsequent repayment workflow before enabling loyalty.

The settlement view is a reconciliation projection. It does not transfer funds. Report entries are capped at the latest 200. Sum REDEEM as positive and REVERSAL as negative, grouped by currency. Keep the existing points and coupon ledgers for historical activity.

## API under /webmall/api/v1

- GET and POST /platform/promotions and /merchants/me/promotions list campaigns with activity and create immutable rules.
- GET /platform/promotions/targets?company=ID and /merchants/me/promotions/targets list eligible stock. Merchant scope comes from the authenticated session.
- POST /platform/promotions/{id}/enabled or /merchants/me/promotions/{id}/enabled takes a JSON boolean.
- GET and POST /platform/rewards/settings read and publish rules. POST /platform/rewards/adjust requires a verified customer email, signed points, reason and a stable UUID key for retries.
- Existing product, checkout, customer wallet and conversion routes remain in use.

## Wallet and returns in V60

V60 extends the existing coupon records with an account-bound credit type, face value, currency, issuer and reason. The wallet_credit view deducts unreleased contributions net of restored credit. V60 extends reward_transaction with a separate receipt-backed refund shape. Historical campaign entries and V59 remain intact.

- Use POST /platform/rewards/credit with a stable UUID key, verified customer email, type GIFT or REFUND, currency, positive amount and reason. This creates a platform liability. A manual grant does not settle a merchant return.
- GET /customers/me/rewards includes credit balances, pending purchase points and conversion rates. Use the checkout wallet to select whole units of the configured conversion rate. Review and confirmation use the existing /customers/me/orders/promotions endpoint. The server checks the authenticated balance and rate on both calls. Only confirmation writes debits.
- GET /merchants/me/promotions/offerings and GET /platform/promotions/offerings?company=ID list eligible service and event targets. Invitation-only events are excluded from the selector.
- Promotional prices on the storefront come from one read-only projection, the `offer` object (`price`, `saving`, `limited`, `endsAt`). Physical products carry it on their listings and detail pages, for the first purchasable unit. Fixed-price direct-sale services carry it on GET /marketplace/services. Paid events return an `offers` map on GET /marketplace/events, keyed by ticket tier ID, and only for the public listing. Quote and booking services and free tickets never carry an offer. The projection applies the same rules and four-decimal rounding as the order, so the displayed price is the price the order receives. It never writes. Checkout and registration still re-run the real allocation, and the client sends the regular price, which the server validates. Platform offers are shown as the same reduced price, but they reduce the payable amount after tax at checkout, so the checkout quote remains the authority on the final total.

- In a completed, paid merchant order, choose Record refund and identify the original receipt, order line, amount returned and external reference. POST /merchants/me/payments/{id}/refunds uses a stable key, lineId, amount and reason. GET on the same path lists the order's refunds. The customer payment response exposes cumulative refunded amounts without merchant notes.
- Use the original receipt currency. Split refunds across receipts and lines as necessary. Each receipt and order is locked during recording. The original line values after merchant reductions and line-specific Webmall contributions weight the final payable amount. Refund caps use cumulative four-decimal rounding. Each refund restores voucher and checkout points proportionally to cumulative monetary refunds. A full refund reverses the first-purchase bonus. Spent points can require platform review.
- The reward_reconciliation view reports original platform funding including credits. Deduct restored credit and recorded refunds once to obtain net entitlement. This is an order-based projection and includes unpaid invoices.
- V62 makes a refund reverse the Webmall-funded share in proportion to the cumulative amount refunded, using the same cumulative rounding. Percentage campaigns are reversed in the reward_reversal table, one row per original allocation and refund key, so a repeated key adds nothing. Promotion-code and checkout-point redemptions are reduced through reward_redemption.restored. net_entitlement subtracts the reversed amounts, and committed_funding (platform funding less restored credit and reversed campaign funding) is the figure the platform overview, the rewards report and the merchant reconciliation table show as funding still committed. A converted-points coupon is reduced in the same way for settlement, but it is not given back to the customer as spendable credit. That is a policy decision still open.
- A company's own team cannot buy from the company (audit F-03). Quotes, orders, grouped and promotion checkouts, guest quotes and checkouts, fixed-price services and counter sales that name a buyer are refused with "You cannot place an order with the company you work for." when the buyer's account, or the contact address of a guest, belongs to an active member of the selling company who holds more than the customer permission set. Paid event tickets share the guarded service-order path but have no test of their own. This is a deterrent, not proof: a team member who buys with an unrelated address, or from a second account, is not detected. The audit's other recommendation, holding earnings until a payment is confirmed by something the merchant does not control, needs a business decision and is not implemented.
- A percentage code made in the portal must state a cap, the most one use can discount (audit F-05). POST `/settings` refuses a percentage code without `cap` and refuses a `cap` on a fixed-value code. The portal asks for "Maximum discount per use" only when the code is a percentage. Codes made before this change keep the terms they were created with. The audit's other point, a budget for automatic campaigns, is not implemented.
- Guessing coupon codes is harder to do and the throttle can no longer lock everyone out (audit F-06). The password-recovery throttle used to refuse every caller once its table filled, so a flood of invented keys locked real users out. It now drops the least-used key to make room. A signed-in customer may check 30 codes in a window (`CustomerAccess.limitCodes`, called from the promotions endpoint). The count is held in memory per instance and cleared every five minutes. Not fixed: the source-address limit trusts `X-Forwarded-For`, and the proxy appends to a value the client sent, so a caller can choose its own address. The fix belongs in the proxy (set the header from `$remote_addr`, not `$proxy_add_x_forwarded_for`). The per-customer coupon limit is skipped for guests, and the guest review call is throttled by email only when `approved` is sent.
- Every refusal now says what was wrong, and each one is written to the log at info level as `Rewards refused: <reason>` (audit F-12). The log has the reason only, with no email and no code. Not done: counters, an audit row when a merchant creates or enables a campaign, logging of redemptions and refunds with order, rule and company ids, and the nightly reconciliation job.
- The platform overview shows an estimate of what outstanding points are worth, per currency (audit F-16): points outstanding times the conversion rate in force now. It is labelled as an estimate because a point is priced when it is spent and the rate can change. A currency with no rate in force is left out. Points expiry and what happens to points when a conversion rule ends are business decisions and are not implemented.



## Release gaps

No card network or bank payout integration, refunds for orders paid entirely with wallet credit, or automatic stock returns. No customer election to convert a cash refund to points. Existing promotional coupons retain their original scopes. Non-combinable campaigns can be settled with wallet credit. POS, negotiated quotes and booking workflows do not receive the new automatic promotions. Merchant-funded loyalty, configurable point expiry and reservation windows, and concurrent redemption stress tests are outstanding. Validate existing production data, user journeys and fiscal reporting on staging before rollout.

## Platform reward administration in V61

The platform owner manages rewards from `/platform` in the merchant portal (Rewards: Overview, Promotions, Rules, Customers, Vouchers, Points ledger). Every route below sits under `/webmall/api/v1/platform/rewards`, requires the signed-in platform owner session over HTTPS, and every change also requires a same-origin request. A merchant session or mock header is refused.

- GET `/overview`, `/customers?search=`, `/customers/{id}`, `/ledger`, `/vouchers`, `/rules` read points, vouchers, rules and platform liability. Lists are capped at 200 rows, customer search at 25.
- POST `/rules/{id}/end` ends a running rule now. Earlier purchases keep the rule they were priced under.
- POST `/vouchers/issue` issues one voucher per distinct verified customer email (up to 100). The batch key makes a retry safe. POST `/credit` issues one voucher and accepts an optional `expiresAt`.
- POST `/vouchers/{code}/revoke` takes a reason, blocks any remaining balance and keeps the history. Repeating the same request (same owner, same reason) changes nothing. A different owner or reason is refused with "already revoked".
- POST `/settings` accepts an optional `perCustomerLimit` for coupon codes. The limit is stored with the new rule. Existing rules stay unchanged.

V61 is additive. It makes `platform_audit.company_id` optional so platform-wide actions can be recorded, adds `reward_rule.per_customer_limit`, adds voucher `expires_at` and revoke columns, and adds `status` and `expires_at` to `wallet_credit`. Rule creation, points adjustments, voucher issue and revoke, rule end, and platform promotion create, activate and deactivate are recorded in `platform_audit` with the acting owner. Repeating a request does not add a second audit row.

Checkout now says why a coupon or voucher was refused: wrong channel or currency, not started, expired, below the minimum, usage limit reached, per-customer limit reached, revoked or fully spent.

Still outstanding: merchant-level analytics for platform promotions, per-promotion usage limits for automatic promotions, and Salesforce synchronisation of the new fields. Salesforce is deliberately untouched.

