# Customer commerce release notes

## Purchase and account lifecycle

The Merchant Portal PointOfSale page supports walk-in purchases, masked exact lookup and registration with consent during a sale. CheckoutService records the agent, company and branch from the authenticated context. A sale can finish before account activation. OrderDetails shows platform funding. Topbar exposes personal rewards, marketplace enrollment and owner acquisition reporting.

The Marketplace Guest, Cart and Orders components support guest quotes, review, seller orders, promotion previews and signed-in checkout. Acquisition creates the customer at confirmation. OrderAssembly and CustomerOrderService retain seller validation and order address snapshots. An unlinked customer has no login. A tracking link lasts 30 days and an activation invitation lasts 24 hours. Invitation delivery is queued after commit using existing mail infrastructure. Phone invitations require an approved relay and subsequent email verification. Activation requires terms acceptance and uses the existing identity and password services. Email alone does not authorize linking an existing account. Eligible merchant users can request shopper verification for their own identity.

CustomerForm accepts referral codes. AccountShell and Rewards expose the referral link, coupons, conversion and recent ledger. Registration attribution uses the explicit referrer or the registering agent where applicable. No historical rewards are inferred.

## Database

V43__customer_acquisition.sql makes customer.user_id optional and unique for linked identities. Customer gains contact, consent, acquisition, registration, referral and hashed guest tracking fields. Account status is derived. Sales orders record agent attribution and support guest snapshots. App users hold a unique referral code and points balance.

V44__promotions.sql adds reward_rule for approved definitions, reward_entry for point movements, reward_coupon for issued codes and reward_redemption for per-order funding. webmall_order_funding and webmall_line_funding expose contributions with cumulative rounding for line allocations.

## API and rules

Under /webmall/api/v1 the guest controller provides GET customers/guest/pickup and POST quote, promotions, confirm, track, invite, email and activate under customers/guest. Signed-in shoppers use customers/me/orders/promotions and customers/me/rewards with POST convert. Merchants use merchants/me/orders lookup, resend and acquisition operations and merchants/me/rewards with POST shopper. Corporate reward-rules and reward-report endpoints under merchants reuse the HTTPS provisioning guard. Keep its credentials server-side. Keep request bodies and link fragments out of logs.

Rewards uses approved effective rules. Welcome coupons follow verification. Referral points use the configured award for the first qualifying verified, fully paid and delivered online purchase meeting the rule minimum. Payment, delivery and verification recheck eligibility. Voids can reverse points up to the current balance. Conversion locks the user balance and uses a retry identifier. Welcome and conversion coupons are online only. General promotions support online, in-store or both. Codes are checked for ownership, expiry, currency, channel, minimum, combination and usage limits. Fixed discounts precede percentage discounts. Online seller shares are assigned in company ID order. Contributions reduce customer payable and preserve original seller amounts. Cancellation releases redemptions. Accounting views do not transfer money.

## Rollout and verification

1. Back up PostgreSQL and test restore. Stage V43 and V44 via Flyway with Java 17 and the postgres profile. Keep existing database, provisioning and recovery mail secrets. Set WEBMALL_MARKETPLACE_ORIGIN to the public HTTPS origin. Only enable phone invitations with WEBMALL_WHATSAPP_ENDPOINT, WEBMALL_WHATSAPP_BEARER and WEBMALL_WHATSAPP_TEMPLATE for a trusted relay accepting to, template and url.
2. Deploy the backend before both React builds. Verify guest and multi-seller orders, signed-in checkout, POS enrollment, invitation expiry and replay, ledger balances, seller totals and cancellation with controlled recipients.
3. Validate Salesforce metadata and run WebmallRewardSyncTest in a sandbox. Check WebmallBackend Named Credential access, assign WebmallRewardAdmin narrowly and test WebmallRewardPublish and WebmallRewardSync using approved WebmallReward__c definitions. Schedule WebmallMetricSync for WebmallMetric__c reporting and verify snapshot dates. Do not enable campaigns before finance approval.
4. If rollback is needed, pause Salesforce jobs and writes, reconcile orders and redemptions, and roll back clients. Keep a compatible backend for unlinked customers. Restore a coordinated backup only after preserving and reconciling later transactions. Do not remove applied migrations.

Local validation passed Java 17 package with 182 tests, layered JAR extraction, 19 targeted PostgreSQL tests, 50 Marketplace tests, 87 Merchant Portal tests and both React production builds. Salesforce source conversion passed. No live org, messaging, browser journey or Railway deployment was verified.

## Release limitations

Before production, verify duplicate submissions with changed payloads and concurrent checkout, ambiguous phone matches, invitation delivery recovery and retention policy. Guest retries use the submitted details in their fingerprint. Changed details may produce another purchase. Existing customer consolidation needs independent proof of ownership. The WhatsApp relay must be provided externally. No automated seller settlement, refund reconciliation beyond voids, merchant-funded campaigns, product-specific targeting or manual points adjustments are included. Validate reporting volume against Salesforce limits.
