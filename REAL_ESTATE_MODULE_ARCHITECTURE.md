# Real Estate module: architecture and implementation report

Scope: `webmall-main-backend`, `webmall-marchant` (Merchant Portal and Webmall Administration) and
`e-com-front-corporate-website` (Marketplace). Phase One only. Online purchases, offers, mortgages, rental agreements,
deposits, escrow, e-signatures and visit scheduling are **not** implemented.

## 1. Existing architecture that shaped the design

| Area | What exists | Consequence |
|---|---|---|
| Commercial abstraction | `product` with `product_type` (PHYSICAL, SERVICE, DIGITAL), unique `(id, company_id, product_type)` (V49) | Reused. Added `PROPERTY` to the same discriminator. No second type field. |
| Categories | `product_category` with `category_type` and a parent link (V48) | Reused. Added type `PROPERTY`; groups and types are rows, not code. |
| Licensing | `license`, `company_license`, views `active_license` and `company_feature` (V47) | Reused. One new license row, `REALESTATE`. A company can hold any combination. |
| Permissions | `permission`, `permission_set`; `CompanyContextInterceptor.licensed()` drops permissions the license does not allow | Reused. `PROPERTY_VIEW/MANAGE` disappear automatically without the license. |
| Media | `product_image` with grants, processing, ordering, S3 cleanup (`ProductImages`) | Reused; only its permission check became type-aware. |
| Customers | `customer`, `app_user`, `CustomerContextHolder`, `/customers/me/**` | Reused. No new customer or account tables. |
| Email | `RecoveryMail` (Resend or SES), `PasswordRecovery.enqueue/token/throttleCustomer`, `AccessLinkService.hash` | Reused; two mail methods added, three helpers made public. |
| Admin | `PlatformController` (owner session, HTTPS check), license assignment | Reused. Real estate endpoints added beside community moderation. |
| Favorites | None server-side. The storefront wishlist is browser-tab storage of product ids. | One small table was necessary. |
| Inquiries, notifications | Only order messages and community alerts, bound to orders or social posts | Not reusable for a property question. One table. |

## 2. Final decisions

1. **A property is a `product` row with `product_type='PROPERTY'`.** Company, title (`name`), description, asking price
   (`sale_price`), category, status, audit columns and the optimistic-lock `version` come from `product`.
2. **Specialised attributes live in `property_detail`**, one optional row per property sharing the product's id. Typed,
   indexed columns: transaction type, rental period, listing status, availability, location, rooms, areas, year,
   condition, fees, links. No JSON blob and no free text for searchable data.
3. **Nature and transaction are separate.** The category says what the property is; `transaction_type` says how it is offered.
4. **A property never takes part in stock, bags, orders or discounts.** The database enforces it (`ck_property_product`:
   not online, not in store, not varied, not a service, no booking). The shopping catalog shows only online products with
   posted stock, so a property can never appear there. The application also excludes property rows from the product
   service, variant setup and the dashboard product count. Reward rules already select only physical, service or event
   offerings, and a test proves a store-wide discount leaves an asking price unchanged.
5. **One license, independent concepts.** `REALESTATE` is one more license. Industry, licenses, offering types and
   transaction types stay independent, so one company can sell furniture, advertise properties, run events and book services.
6. **Dynamic forms with one source of truth.** `PropertyRules` maps the three groups to required and hidden fields.
   `GET /merchants/me/properties/categories` sends the rules to the form; the same rules are enforced on save and on
   publish. Drafts may be incomplete; publishing is refused until the required fields are set.
7. **Recommendations are not favorites.** Their own provenance table means a broker can never alter a customer's list,
   and dismissing a recommendation never touches saved properties.
8. **No third-party map or tile service.** The map view plots the privacy-rounded coordinates on an inline SVG: no new
   dependency, no external request, no key to manage. It is a result map, not a pannable street map (see limitations).

## 3. Tables

### Modified
| Table | Change |
|---|---|
| `product` | `product_type` allows `PROPERTY`; `category_type` allows `PRODUCT` or `PROPERTY`; checks `ck_property_product`, `ck_property_category_type`. |
| `product_category` | `category_type` allows `PROPERTY`; 3 groups and 22 property types seeded. |
| `license` | PostgreSQL `ck_license_features` allows `REALESTATE`; one license row added. |
| `customer` | `property_emails` (opt out of broker emails). |
| `permission`, `permission_set_permission` | `PROPERTY_VIEW`, `PROPERTY_MANAGE` granted to `STANDARD_COMPANY_OWNER`. |

### New, with justification
| Table | Why no existing table can hold it |
|---|---|
| `property_detail` | Location, rooms, areas and transaction do not belong on every product and need typed indexes. |
| `property_amenity` | Multi-valued, filterable attribute limited to a fixed list. |
| `customer_favorite` | No server-side favorites store exists. Generic `(customer, product)`; the API accepts public properties only. |
| `property_inquiry` | Customer, company, broker, contact method and a four-state lifecycle. Order messages need an order. |
| `property_recommendation` | Provenance (company, sender, recipient email, customer once known, message, status) that must stay apart from favorites. |
| `property_invitation` | Single-use expiring token per company and recipient. Existing tokens are tied to guest orders or merchant owners. |
| `property_report` | Customer reports of a listing for administrators. Existing reports are tied to community posts. |

Tenant-owned rows use composite foreign keys to `product(id, company_id, product_type)` and
`company_user(user_id, company_id)`, so a row cannot reference another company's property or broker.

## 4. Updated ERD (new and changed parts)

```mermaid
erDiagram
    COMPANY ||--o{ PRODUCT : owns
    COMPANY ||--o{ COMPANY_LICENSE : holds
    LICENSE ||--o{ COMPANY_LICENSE : grants
    PRODUCT_CATEGORY ||--o{ PRODUCT : classifies
    PRODUCT_CATEGORY ||--o{ PRODUCT_CATEGORY : "group contains type"
    PRODUCT ||--o| PROPERTY_DETAIL : "type = PROPERTY"
    PRODUCT ||--o{ PRODUCT_IMAGE : media
    PROPERTY_DETAIL ||--o{ PROPERTY_AMENITY : has
    COMPANY_USER ||--o{ PROPERTY_DETAIL : "responsible broker"
    CUSTOMER ||--o{ CUSTOMER_FAVORITE : saves
    PRODUCT ||--o{ CUSTOMER_FAVORITE : saved
    CUSTOMER ||--o{ PROPERTY_INQUIRY : asks
    PRODUCT ||--o{ PROPERTY_INQUIRY : about
    PRODUCT ||--o{ PROPERTY_RECOMMENDATION : recommended
    COMPANY_USER ||--o{ PROPERTY_RECOMMENDATION : sends
    CUSTOMER |o--o{ PROPERTY_RECOMMENDATION : "receives (once verified)"
    COMPANY ||--o{ PROPERTY_INVITATION : "invites by email"
    CUSTOMER ||--o{ PROPERTY_REPORT : reports
    PRODUCT ||--o{ PROPERTY_REPORT : reported
```

**Shared abstractions:** `company`, `product`, `product_category`, `product_image`, `customer`, `license`, permissions.
**Specialised:** `property_detail`, `property_amenity`. **Shared infrastructure reused:** mail queue, rate limiting,
image pipeline, platform owner session. **Domain rules:** `PropertyRules`, `PropertyMarketplace.VISIBLE`,
`PropertyRecommendations` limits.

## 5. Migrations

| File | Content |
|---|---|
| `V64__property_types.java` | Replaces the inline `product` and `product_category` type checks. Their generated names differ between H2 and PostgreSQL, so they are found by definition. Also extends the PostgreSQL license-feature constraint. |
| `V65__real_estate.sql` | License, permissions, 3 groups and 22 property types, the two `product` checks. |
| `V66__real_estate_tables.sql` | `property_detail`, `property_amenity`, `customer_favorite` and their indexes. |
| `V67__real_estate_workflows.sql` | `property_inquiry`, `property_recommendation`, `property_invitation`, `property_report`, `customer.property_emails`. |

All run on H2 (tests) and PostgreSQL 16 with no dialect branches except V64's catalog lookup.

## 6. Licensing integration

* `REALESTATE` is a normal row in `license`; the platform owner assigns it with the existing
  `POST /platform/companies/{id}/licenses`.
* `CompanyContextInterceptor.licensed()` removes `PROPERTY_VIEW/MANAGE` from every request when the license is not active,
  so every real estate endpoint answers **403** without it. There is no second check to forget.
* The permissions are on the owner set only. Shipped Manager and Staff sets stay unchanged so existing roles keep working
  for companies without the license; an owner gives brokers access through a custom permission set.
* Publishing re-checks that the company is active. The public API shows a listing only while the company still holds an
  active `REALESTATE` license: suspending the license hides every listing at once.
* Customers need no license and no extra permission to browse, save, ask or receive recommendations.


## 7. Workflows

### Property publication
`DRAFT → PUBLISHED → DRAFT | ARCHIVED`, plus `SUSPENDED` set only by Webmall Administration.
* Create and edit work on drafts with gaps. **Publish** refuses until the type's required fields are present, the asking
  price is positive and the company is active.
* A property is public only while: product `ACTIVE`, listing `PUBLISHED`, availability `AVAILABLE` or `RESERVED`, company
  `ACTIVE` and the company holds an active `REALESTATE` license (`PropertyMarketplace.VISIBLE`, one SQL fragment used by
  search, detail, related listings, saved and recommended lists, the seller flag and the profile).
* Marking a property `SOLD`, `RENTED` or `UNAVAILABLE` removes it from the marketplace immediately.
* A suspended listing cannot be published, unpublished or archived by its owner.
* Duplicate creates a draft with a new reference (`-C1`, `-C2`…) and no photographs or publication date.

### Customer favorites
`PUT/DELETE /customers/me/properties/favorites/{id}`. Server-side, per account, at most 200, public properties only.
A saved property that later stops being public stays in the list as "No longer available" and can be removed.
A guest who presses Save is sent to sign in; nothing is stored in the browser.

### Broker recommendation (existing customer)
```mermaid
sequenceDiagram
    participant B as Broker (Merchant Portal)
    participant API as PropertyRecommendations
    participant DB as Database
    participant Q as Mail queue
    participant C as Customer
    B->>API: POST /merchants/me/property-recommendations {propertyIds, email, message}
    API->>API: PROPERTY_MANAGE and REALESTATE license (interceptor)
    API->>DB: lock company row; own, published, available properties only
    API->>DB: verified active customer for email? yes
    API->>DB: pending rows of this email become ACTIVE
    API->>DB: insert ACTIVE recommendations (skip existing pairs)
    API-->>B: 202 {recommended: n}
    API->>Q: after commit: email (unless the customer opted out)
    Q-->>C: "Properties recommended by <agency>" with a sign-in link
    C->>API: GET /customers/me/properties/recommendations
    C->>API: DELETE .../recommendations/{id} (dismiss, favorites untouched)
```

### Prospective customer invitation and activation
```mermaid
sequenceDiagram
    participant B as Broker
    participant API as PropertyRecommendations
    participant DB as Database
    participant P as Prospect
    participant ID as Existing sign-up and verification
    B->>API: POST recommendation {email not registered}
    API->>DB: PENDING recommendations (no customer, no account)
    API->>DB: one invitation per company+email, only SHA-256 of the token stored, 7 days
    API-->>B: 202 (same answer as for an existing customer)
    API->>P: email with /real-estate/invitation#token (fragment, never logged)
    P->>ID: create account with that address, verify email (existing flow)
    P->>API: POST /customers/me/properties/invitations/claim {token}
    API->>DB: token valid, unused, unexpired, equals the verified account email
    API->>DB: mark token used; PENDING rows become ACTIVE for this customer
    API-->>P: 200 {claimed: n}; page redirects to My properties, Recommended
```
No account or credentials are ever created for the prospect, a broker cannot see whether the address was registered,
and a forwarded link is useless to anyone signed in under a different address.

### Inquiry
A signed-in customer posts `{propertyId, message, contactMethod, contactPhone?}`. The row is created `NEW`, the
responsible broker (or the company address when none is set) is emailed after commit, and the customer sees it under
My properties → My inquiries. Brokers set `NEW → IN_PROGRESS → RESPONDED → CLOSED` in the Merchant Portal. Nothing creates an
order, payment, reservation or offer.

## 8. Marketplace navigation
* **Desktop header:** a *Real Estate* menu beside Shop, Services and Events (sale, rent, commercial, land, saved).
* **Mobile bottom bar:** Home, Shop, **Real Estate**, Community, Bag (five slots, replacing nothing; the active state follows the section).
* **Footer, mobile menu and the global search destinations:** Real Estate and *Saved and recommended properties*.
* **Account:** a *Properties* tab with Saved, Recommended by brokers (company and broker named, dismissable) and My inquiries.
* Property pages show Contact, Call, Save and Report. They show no bag, buy or checkout control.
* **Real Estate landing page:** one listing of every published property, newest first, 24 per page, under the same search
  row as the results page. Recent listings are not a section of their own: a card shows a **New** badge over the top-left
  of its photograph (the Save heart stays top-right) for as long as `publishedAt` is within the last 14 days. The window
  is the storefront build setting `REACT_APP_NEW_LISTING_DAYS`, and the badge is worked out in the browser each time the
  card is drawn, so no field, job or migration is involved.
* Terminology: `webmall-marchant/src/pages/realestate/terms.js` centralises the module vocabulary (Property, Prospect,
  Broker, Asking price, Property type, Property inquiry, Saved property) for the portal; the marketplace keeps its words in
  `PropertyCard.js`. Neither is chosen by company industry.

## 9. Merchant Portal
* **Real Estate** sidebar group (Properties, Inquiries), shown only with the license and `PROPERTY_VIEW`, independent of
  whether the company sells goods.
* **Properties:** indicator tiles (published, drafts, for sale, for rent, sold or rented, new and unanswered inquiries,
  recommendations in 30 days), searchable and filterable paged table, multi-select with *Recommend to customer*.
* **Property page:** one form whose required and hidden fields follow the property type, availability, publish,
  unpublish, duplicate, archive, recommend, and the existing photograph manager.
* **Inquiries:** inbox with tel and mailto links and a status control.
* Property views and engagement are **not** reported: nothing in the platform tracks them reliably yet.

## 10. Company public profile
The seller payload gains `properties` (true while the company has a public listing). The profile adds a **Properties**
section beside Store, Services and Events, from the same `merchant` filter as the search. Nothing else about profiles,
branding, slugs or domains changed.


## 11. Security and authorization model

| Control | How it is enforced |
|---|---|
| Authentication | Existing merchant, customer and platform sessions. Property endpoints add none of their own. |
| License | `CompanyContextInterceptor` removes `PROPERTY_*` without an active `REALESTATE` license (403). Public queries re-check the license, so a revoked license hides every listing. |
| Capability | `PROPERTY_VIEW` (read, inbox) and `PROPERTY_MANAGE` (write, publish, recommend). Staff and Manager sets do not carry them. |
| Tenant isolation | Every query filters by the company id of the server-side context, never by a request value. Foreign ids answer 404. Composite foreign keys repeat the rule in the database. |
| Object level | A broker without `PROPERTY_MANAGE` sees only inquiries assigned to them. Recommendations accept only the sender's own published, available properties. Photo routes use the property permissions for property rows. |
| Validation | Bean Validation on every request record, fixed-pattern enums, parameterised SQL throughout, sort order mapped to a fixed fragment, HTTPS-only media links, unknown amenities rejected. |
| XSS | React escapes output; descriptions are shown as text (`whitespace-pre-line`), never as HTML. External links use `rel="noopener noreferrer"`. |
| CSRF | No new mechanism: property endpoints inherit the existing session and same-origin handling, and platform POSTs keep the existing HTTPS transport check. |
| Rate limits | Per customer, per 5-minute window: 10 inquiries, 10 reports, 10 claims; at most 3 open inquiries per property and 200 favorites. Per broker per 24 h: 30 distinct recipients and 10 new invitations. Per company per 24 h: 200 recipients. |
| Invitation tokens | 256-bit random, only the SHA-256 is stored, 7 days, single use, one per company and recipient, not re-issued within 10 minutes, and claimable only by a verified account whose email equals the invited address. The token travels in the URL fragment and is removed from the address bar on load. |
| Enumeration | A broker always receives `202` whether or not the address has an account. Brokers see a customer's first name and chosen contact detail in an inquiry, nothing else. |
| Idempotency | `unique(product_id, recipient_email)` plus a company row lock: repeating a recommendation creates nothing and sends no second email. Provider calls carry an idempotency key. |
| Privacy | Street address and postal code are returned only when the broker enables *Show exact address*; otherwise coordinates are rounded to 2 decimals (about 1 km). Customers can switch broker emails off. |
| Audit | Platform decisions are written to `platform_audit` (the company history the license screen already shows). Recommendations are logged with company, sender and counts, never email addresses. Product rows keep `created_by`, `updated_by` and `version`. |
| Disclosure | Listing pages say Webmall is not a real estate broker and takes no part in transactions. Licence numbers are not collected in Phase One (section 14). |

## 12. API endpoints

**Public** `GET /marketplace/properties` (filters `q, type, group, category, country, city, merchant, min, max, bedrooms,
bathrooms, minArea, maxArea, amenity, south, north, west, east`; `sort` = `new|price_asc|price_desc|area`; `page`; `size`
up to 60), `GET /marketplace/properties/facets`, `GET /marketplace/properties/{id}`. `GET /marketplace/sellers/{slug}`
gains `properties`.

**Customer** (`/customers/me/properties`): `GET favorites`, `GET favorites/ids`, `PUT|DELETE favorites/{id}`,
`GET recommendations`, `DELETE recommendations/{id}`, `POST inquiries`, `GET inquiries`, `POST {id}/report`,
`GET|PUT preferences`, `POST invitations/claim`.

**Merchant** (`/merchants/me`): `GET properties`, `GET properties/summary`, `GET properties/categories`,
`GET properties/brokers`, `GET|PUT properties/{id}`, `POST properties`, `POST properties/{id}/publish|unpublish|archive|duplicate`,
`PUT properties/{id}/availability`, `POST property-recommendations`, `GET property-inquiries`,
`PUT property-inquiries/{id}/status`. Photographs use the existing `products/{id}/images/**` routes.

**Platform** (`/platform/real-estate`): `GET overview|listings|reports` and
`POST listings/{id}/suspend|restore|dismiss-reports`. License assignment uses the existing
`POST /platform/companies/{id}/licenses`.


## 13. Testing results

| Suite | Result |
|---|---|
| Backend on H2, full suite | **279 / 279 pass**: 254 existing tests plus 25 new |
| New backend classes | `PropertyManagementTests` 7, `PropertyMarketplaceTests` 6, `PropertyCustomerTests` 5, `PropertyRecommendationTests` 3, `PropertyInvitationTests` 3, `PropertyModerationTests` 1 |
| PostgreSQL 16, fresh database, migrations V1 to V67 | **64 / 64 pass** for the new classes except moderation, plus `CustomerApiTests`, `IdentityModelTests`, `BranchAndUserApiTests` and `MarketplaceTests`. The full suite was not run on PostgreSQL. `PropertyModerationTests` pins an in-memory H2 URL like `PlatformDirectoryTests`, so it runs on H2 only. |
| Merchant Portal | 124 / 124 pass (20 suites, 8 new tests); production build compiles |
| Marketplace | 137 / 137 pass (12 suites, 9 new tests); production build compiles |
| Existing assertions changed | One: `IdentityModelTests` expects 30 permissions in the owner set (was 28). |

Automated coverage of the acceptance list: 1 license gate, 2 several licenses on one company, 3 lifecycle, 4 form rules,
5 marketplace visibility, 6 public profile, 8 search and filters, 9 favorites, 10 inquiries, 11 broker inbox, 12 and 13
recommendations to existing and new customers, 14 invitation, 15 claim after verification, 16 duplicates, 17 expired and
reused tokens, 18 unauthorised access, 19 recommended versus saved, 20 unavailable items, 21 not orderable,
22 rewards, 23 regression suites.

**Not verified:** items 7 and 24 (navigation and layout on desktop, tablet and phone). They are supported by the
structure (a five-entry bottom bar, 44 px touch targets, keyboard-reachable controls, responsive grids), but **no
browser was opened**, so they need a manual pass. Email delivery was tested with a mocked mail sender, not a live
Resend or SES account.

## 14. Remaining limitations

* **Map:** an SVG plot of result positions, not a pannable street map. A tile map needs a provider, a key and a
  content-security-policy decision. The `south/north/west/east` filters and approximate coordinates are ready for it.
* **No engagement metrics:** nothing counts property views yet, so the dashboard omits them instead of inventing numbers.
* **Broker licensing:** agency and broker licence numbers and verification documents are not collected. The existing
  `company.verified` flag is shown as "Verified".
* **Documents:** publicly shareable documents are not implemented. Photographs, a video link and a tour link only.
* **Email:** plain text with branded wording. `RecoveryMail` has no HTML template system to extend.
* **In-app notifications:** the platform has none for customers, so a recommendation is an email plus an account list.
* **Account deletion** does not purge favorites, inquiries or recommendations (the same gap exists for orders).
* **Direct broker access:** the owner set carries `PROPERTY_*`. Other employees need a custom permission set from the owner.
* **Mock-auth tests:** customer endpoints were exercised through the test header authentication, not a full login.

## 15. Future extensions (not implemented)
Visit scheduling and offers (a `property_offer` table referencing `property_inquiry`), a licence registry per agency
and broker, saved searches with alerts, tile maps with clustering, document sharing with scanning, per-listing view
counters for the dashboard and HTML email templates.

**Note on "Schedule a visit".** The link on each property card opens the property page with the inquiry form ready
(`/real-estate/{id}?visit=1`), titled *Schedule a visit* and pre-filled with a request for dates and times. It creates an
ordinary inquiry, so the broker replies by email or telephone to agree a time. Nothing is booked, there is no calendar or
availability model, and the page says so. A real booking flow is the first item above.

