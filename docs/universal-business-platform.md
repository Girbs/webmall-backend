# Webmall business platform implementation report

## Scope

The Spring Boot monolith, both React projects and Salesforce source share the existing company and user identifiers. No external applications, DNS changes or new payment providers are required. This is a partial implementation for staging. No live environment was changed.

## Schema and migration order

| Flyway | Changes and relationships |
| --- | --- |
| V47 | Company gains independent directory visibility, public contacts, WhatsApp, portfolio, first publication, ownership and verification fields. Removes the mandatory sales channel. Company → company_license → license is many-to-many. The active_license and company_feature views use the database clock. |
| V48 | product_category supports BUSINESS, PRODUCT and EVENT with same-type parent keys. Company → company_category → business category supports secondary membership and one primary slot. Legacy business_category remains the primary for older clients. Product category assignments require PRODUCT. |
| V49 | product gains type, pricing model, internal-service flag and booking requirement. sales_order gains order type, scheduling flag, revision, quotation dates, terms and deposit. order_line references product_variant and the company-owned product with matching type. Only physical lines can and must reference stock. Backfills existing parents using variant IDs. order_activity stores the issued document snapshot. |
| V50 | Company → resource → reservation supports weekly JSONB schedules, timezone, timed holds, bookings and operational blocks. Bookings link to the scoped order and the first service line. A booking covers the service engagement as a whole. |
| V51 | PostgreSQL validates feature arrays and uses native JSONB membership. H2 retains the compatibility view. |

The existing INDIVIDUAL merchant type allows a personal legal name without incorporation or registration number. Company settings reuse existing branch, logo, banner and storefront records. Previously private companies must opt in. Online sellers keep their existing discovery path with Commerce. Public contact fields are separate from administrative contacts.

## Access and operations

The session interceptor intersects license features with the existing owner and per-branch permissions on every merchant request. Portal navigation uses the session feature list. Reload the session after a corporate change. Category membership never grants permissions.

| Feature | Behavior |
| --- | --- |
| PRESENCE | Directory-only publication when both profile publication and directory visibility are enabled |
| COMMERCE | Online sales, commercial products and shared catalog and orders |
| SERVICES | Service catalog, direct inquiries, quotations and shared orders |
| SCHEDULING | Company administrator calendar, availability checks and booking holds |
| ENTERTAINMENT | Published entertainment or music discovery |
| INVENTORY | Stock, suppliers, transfers, adjustments, counts and receptions |
| POS | Checkout with Commerce and existing branch, stock, payment and shipment permissions |
| FINANCE | Payment access and deposit proposals |
| DELIVERY | Shipment permissions |
| ANALYTICS | Existing dashboard endpoint |
| EVENTS | Entitlement code only. Ticketing is deferred. |

The initial licenses are one feature each. V47 backfills presence for everyone, Services for service providers and the retail bundle for selling companies or those with products. New corporate registrations use the channel flags. Review these starting assignments before rollout. A company cannot grant itself a license through profile settings.

## REST and screens

All paths below are relative to `/webmall/api/v1`. Existing authentication, branch scoping, price and tax calculations, stock locks, document numbers, payment records and activity mail queues remain in use.

- Merchant Business Profile edits public details, publication, primary and secondary categories. The session returns effective features. Products supports PHYSICAL, SERVICE and DIGITAL plus UNIT, FIXED, HOURLY, DAILY and QUOTE metadata.
- Directory and storefront use `GET marketplace/sellers` and its slug route. Area filters support SERVICES and ENTERTAINMENT. The availability endpoint `GET marketplace/availability?slug=…&start=…&end=…` takes UTC instants and returns only a boolean across eligible resources. It makes no hold.
- `GET/POST merchants/me/resources` and `GET/POST merchants/me/calendar` power the new Calendar page. `DELETE merchants/me/calendar/{id}` releases non-booking blocks. Resource rows serialize writes with a database lock. The interval test uses an exclusive end. Expired holds cease blocking even before cleanup.
- `POST customers/me/orders/request` creates a REQUESTED order. Send the same requestKey UUID on retries. The server locks the customer and validates replays. Preferred dates, budget and location are included in the request notes.
- Merchant Order Details issues a proposal through `POST merchants/me/orders/{id}/proposal`. An internal private service and default variant are created on demand for custom work. The merchant supplies the agreed scope, price, quantity, terms, expiry, optional appointment and deposit. Adding physical merchandise allocates FIFO lots at issue, with handover alongside the service. The transaction rolls back if the slot or stock is unavailable. A revision replaces a pending quote and releases the previous hold. Mixed stock quotes must be cancelled and re-requested to change reserved goods.
- The customer order page offers a print layout for browser PDF export. `POST customers/me/orders/{id}/decision` checks ownership, revision, stage and validity. Declining cancels the order. Acceptance locks terms. Zero-deposit bookings confirm the reservation on acceptance. For scheduled deposits, recording sufficient funds through existing merchant Payments confirms both order and reservation. The merchant advances other accepted orders and completes work through `POST merchants/me/orders/{id}/advance?from=…`. The server checks the deposit and appointment end. The existing order activity records the transitions. Commercial stage, fulfillment and payment remain distinct.
- Salesforce Flow action **Apply Webmall company changes** uses the WebmallBackend Named Credential and requires Manage_Webmall_Licenses. Send one account and owner contact pair per call. For `POST merchants/licenses` provide code, ACTIVE, SUSPENDED or REVOKED status, startAt and optional endAt. Reassign the same code to renew. For `POST merchants/governance` provide verified and the complete secondary category collection instead. Both endpoints require TLS, the existing provisioning credential and matching Salesforce identifiers. The active license view requires no Salesforce request.

## Validation

- Full Maven regression on H2 passed 190 tests. An isolated PostgreSQL 17 instance applied all 51 migrations on fresh databases. The final PostgreSQL run passed 41 tests across ServiceOrderTests, CompanyApiTests, MarketplaceTests, CatalogApiTests, PaymentApiTests and ShipmentApiTests. The temporary server was stopped.
- Tests cover public opt-in and contact privacy, suspension, expired licenses, owner and customer isolation, repeated submissions, stale quote decisions, custom service creation, quote snapshots, schedule conflicts, performance plus physical goods, stock allocation and deposit confirmation.
- Merchant Portal passed 100 tests. Marketplace passed 63 on independent rerun. One earlier concurrent run failed the mobile menu assertion on the password route. Both React production builds passed. No live Salesforce, real email, browser device, payment gateway or load test was run.

## Staging and release

1. Back up PostgreSQL. Rehearse the upgrade on a copy containing historical orders, categories and variants. Check V49 lock duration and verify all old lines have valid parents. Avoid mixed-version writes because older servers omit the new required catalog parent. Roll back by restoring the backup with the previous server if needed.
2. Deploy the backend with existing production authentication, Flyway, media and notification settings. Verify entitlement backfill before reopening traffic. Deploy both React builds with their existing API configuration.
3. Rotate the pre-existing sandbox override credential in WebmallBackendService. Remove the source override after configuring Named Credential access for current onboarding. Deploy and test the Apex action and custom permission in a sandbox. Grant to corporate operators only. Configure an authorized single-record Flow with a callout transaction and a fault path. No Salesforce metadata was deployed.
4. Test a presence-only individual with a public contact and private administrative email. Confirm directory appearance only after publication. License Services, Scheduling and Finance, enable services, create a resource and check working hours. Request a quote from a different customer account. Try an overlapping slot. Accept, record the deposit once and verify calendar confirmation. Repeat without scheduling and complete the consulting order.
5. Add Commerce and Inventory, receive physical CDs, and test both ordinary retail and mixed quotes. Confirm a cancelled quote releases stock and availability. Suspend the relevant entitlement, refresh the portal and verify the protected API rejects changes. Check historical sales, messages, POS and shipment records.

## Remaining gaps and risks

- No automated card collection, standalone digital checkout or secure download delivery, instant bookings, full rentals, new ticketing or event management. Digital lines can be quoted. Hourly and daily quantities are entered by the merchant.
- Calendar administration currently uses company-wide management rights, a single recurring window per day set and the next 200 entries. Resource editing, branch-specific calendars, independent time slots per line, concurrency stress tests and automated recovery for partial deposits that outlive holds remain open. Review paid expirations manually before rescheduling or refunding.
- Stored snapshots are append-only through the application. There is no separate immutable archive, signed PDF or historic revision download. Browser print is available for the current quote. New stages need a reporting audit because legacy operational reports can count a service request as a placed sale.
- Business classification is a controlled vocabulary. Governance can assign secondary categories and verification. Arbitrary taxonomy administration, subscription packaging UI, ownership claims, expanded legal metadata, language preferences, public gallery, comprehensive locations, reviews, events, professional analytics, domain mapping and full dashboard redesign remain open. Existing Salesforce onboarding defaults still require review for non-retail organizations.
- Test upgrades, tenant authorization under custom roles, concurrent bookings and payment reversals on staging before enabling production. The Salesforce action has not been compiled against an org. There is no claim of end-to-end production readiness.

## Changed file inventory

### webmall-main-backend

- `src/main/java/com/webmall/bootstrap/MerchantDemo.java`
- `src/main/java/com/webmall/catalog/api/CatalogDtos.java`
- `src/main/java/com/webmall/catalog/domain/Product.java`
- `src/main/java/com/webmall/catalog/domain/ProductCategory.java`
- `src/main/java/com/webmall/catalog/repository/ProductCategoryRepository.java`
- `src/main/java/com/webmall/catalog/service/ProductCategoryService.java`
- `src/main/java/com/webmall/catalog/service/ProductLookup.java`
- `src/main/java/com/webmall/catalog/service/ProductService.java`
- `src/main/java/com/webmall/catalog/service/VariantCatalog.java`
- `src/main/java/com/webmall/catalog/web/MarketplaceController.java`
- `src/main/java/com/webmall/company/api/CompanyLookup.java`
- `src/main/java/com/webmall/company/api/CompanyView.java`
- `src/main/java/com/webmall/company/api/RegisterCompanyRequest.java`
- `src/main/java/com/webmall/company/api/UpdateCompanyRequest.java`
- `src/main/java/com/webmall/company/domain/BusinessCategory.java`
- `src/main/java/com/webmall/company/domain/Company.java`
- `src/main/java/com/webmall/company/service/CompanyMapper.java`
- `src/main/java/com/webmall/company/service/CompanyService.java`
- `src/main/java/com/webmall/company/web/CompanyController.java`
- `src/main/java/com/webmall/identity/api/SessionView.java`
- `src/main/java/com/webmall/identity/security/CompanyContexts.java`
- `src/main/java/com/webmall/identity/web/SessionController.java`
- `src/main/java/com/webmall/inventory/service/ReceptionService.java`
- `src/main/java/com/webmall/sales/api/OrderDtos.java`
- `src/main/java/com/webmall/sales/domain/OrderLine.java`
- `src/main/java/com/webmall/sales/domain/SalesOrder.java`
- `src/main/java/com/webmall/sales/service/CheckoutService.java`
- `src/main/java/com/webmall/sales/service/CustomerOrderService.java`
- `src/main/java/com/webmall/sales/service/DashboardService.java`
- `src/main/java/com/webmall/sales/service/OrderActivity.java`
- `src/main/java/com/webmall/sales/service/OrderAssembly.java`
- `src/main/java/com/webmall/sales/service/OrderCanceller.java`
- `src/main/java/com/webmall/sales/service/OrderViews.java`
- `src/main/java/com/webmall/sales/service/OrderWorkflow.java`
- `src/main/java/com/webmall/sales/service/PaymentService.java`
- `src/main/java/com/webmall/shared/security/CompanyContext.java`
- `src/main/java/com/webmall/shared/security/CompanyContextInterceptor.java`
- `src/test/java/com/webmall/portal/CatalogApiTests.java`
- `src/test/java/com/webmall/portal/CompanyApiTests.java`
- `docs/universal-business-platform.md`
- `src/main/java/com/webmall/sales/service/ResourceCalendar.java`
- `src/main/java/com/webmall/sales/service/ServiceOrders.java`
- `src/main/java/db/migration/V51__validate_license_features.java`
- `src/main/resources/db/migration/V47__business_presence_and_licenses.sql`
- `src/main/resources/db/migration/V48__typed_categories.sql`
- `src/main/resources/db/migration/V49__commercial_lines.sql`
- `src/main/resources/db/migration/V50__resource_calendar.sql`
- `src/test/java/com/webmall/portal/ServiceOrderTests.java`

### webmall-marchant

- `src/App.js`
- `src/App.test.js`
- `src/api/merchantApi.js`
- `src/auth/SessionContext.js`
- `src/layout/navigation.js`
- `src/pages/OverviewPage.js`
- `src/pages/catalog/ProductsPage.js`
- `src/pages/sales/OrderDetails.js`
- `src/pages/sales/OrderTables.js`
- `src/pages/sales/OrdersPage.js`
- `src/pages/settings/BusinessProfilePage.js`
- `src/pages/settings/ProfileBasicsSections.js`
- `src/pages/settings/ProfileChannelSections.js`
- `src/pages/settings/options.js`
- `src/pages/settings/profileForm.js`
- `src/pages/sales/Calendar.js`
- `src/pages/sales/ServiceQuote.js`
- `src/pages/sales/ServiceQuote.test.js`

### e-com-front-corporate-website

- `corporatewebsite/src/store/Catalog.js`
- `corporatewebsite/src/store/Merchants.js`
- `corporatewebsite/src/store/OrderRecord.js`
- `corporatewebsite/src/store/OrderTable.js`
- `corporatewebsite/src/store/Orders.js`
- `corporatewebsite/src/store/ui.js`
- `corporatewebsite/src/store/ServiceRequest.js`
- `corporatewebsite/src/store/ServiceRequest.test.js`

### webmall-corporate

- `force-app/main/default/classes/WebmallBackendService.cls`
- `force-app/main/default/customPermissions/Manage_Webmall_Licenses.customPermission-meta.xml`

