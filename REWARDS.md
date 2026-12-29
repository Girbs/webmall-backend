# Online product promotions

This release covers percentage discounts for physical products in marketplace checkout. It is not a stored-value or refund processor.

## Deployment and verification

1. Back up the database and rehearse migration V59 on a staging PostgreSQL copy. Deploy the backend before either frontend. Leave automatic campaigns disabled until pricing and tax reconciliation have been verified for each market.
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

The platform configures points per currency unit. A verified customer's fully paid completed order earns whole points rounded down on payable less tax, after discounts and converted coupons. No separate shipping or voucher tender allocation exists. A void reverses purchase points once. Spent points require review and can prevent a void. Test the void and subsequent repayment workflow before enabling loyalty.

The settlement view is a reconciliation projection. It does not transfer funds. Report entries are capped at the latest 200. Sum REDEEM as positive and REVERSAL as negative, grouped by currency. Keep the existing points and coupon ledgers for historical activity.

## API under /webmall/api/v1

- GET and POST /platform/promotions and /merchants/me/promotions list campaigns with activity and create immutable rules.
- GET /platform/promotions/targets?company=ID and /merchants/me/promotions/targets list eligible stock. Merchant scope comes from the authenticated session.
- POST /platform/promotions/{id}/enabled or /merchants/me/promotions/{id}/enabled takes a JSON boolean.
- GET and POST /platform/rewards/settings read and publish rules. POST /platform/rewards/adjust requires a verified customer email, signed points, reason and a stable UUID key for retries.
- Existing product, checkout, customer wallet and conversion routes remain in use.

## Release gaps

No direct point tender, gift or refund balances, partial return allocation, processor refund, merchant-funded points, standalone service or event promotions, or POS automatic promotions. Coupon codes retain existing scopes. Pending, expiring and reserved points, full analytics, concurrent redemption stress testing and production PostgreSQL verification are outstanding.
