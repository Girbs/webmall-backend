# Business experience audit and staging guide

## Findings

The existing Company directory, permission filtering, time-limited license assignments, stock allocation, order assembly, quotation snapshots, scheduling holds and recorded payments already supplied most of the business workflow. The public profile only exposed shopping and an information panel. Services shared the product form, professional discovery was mostly a directory, and the availability client rejected the boolean returned by the API. Entertainment alone could not receive inquiries. The Events license had no equivalent merchant ticket workflow. Salesforce merchant provisioning remains unchanged. Platform administration uses the existing pinned owner identity.

## Setup

1. Run the Spring Boot migrations on a staging copy first. V53 creates business_event, admission_tier and admission to represent dates, capacity, price options and individually redeemable credentials. V54 adds optional duration and location to Product. V55 associates an inquiry with the requested Product and stores one replaceable rating per fulfilled SalesOrder. Existing company, customer, order, order line, product variant, resource, reservation and payment records remain authoritative.
2. Build the Merchant Portal with REACT_APP_MARKETPLACE_ORIGIN set to the public HTTPS marketplace origin without a trailing slash. This enables profile links and complete invitation URLs. Install the Marketplace lock file including qrcode.react. QR rendering is local.
3. Sign in at /platform, select Assign license beside the company and choose a module. Verify dates and save. Refresh the merchant session. Use Presence, publish the profile and opt into the directory for businesses without an online store. Existing eligible online retailers keep their discovery rules.
4. Enable Services & bookings to accept requests. Entertainment or Services supports direct requests. Services enables catalog entries. Choose Active and Publish on business profile. Fixed non-bookable services support direct orders. Quotes and scheduled work go through Requests and Quotations. Configure resources under Calendar for Availability. Select Finance for deposit collection and paid tickets.
5. Under Events create a draft, review details and publish. Information and external registration events have no internal tickets. Free or paid registrations are limited to one per customer and event. The paid flow creates an accepted, non-stock service order using the existing internal product and variant. Record payment in Orders. Buyers open Events → My tickets and refresh to obtain their QR code. Use a keyboard-mode scanner or enter its value in Check-in. The ticket list never returns the admission secret to the operator.
6. Smoke-test on PostgreSQL with separate owner, merchant, staff and customer sessions before production. Exercise parallel last-seat attempts, duplicate scans, payment voids, cancellations, license expiry, private link handling, timezone boundaries and mobile navigation. Keep invitation links and admission codes out of logs. A private invitation is a shareable bearer link. It is not a named guest list.

## Scenario coverage

| Business | Local evidence | Still to verify live |
| --- | --- | --- |
| Memorial Band | Entertainment without Services, custom performance with CD stock, scheduling, acceptance and deposit. Paid concert test separately covers payment, capacity and duplicate admission. | Single browser journey combining both transactions, digital delivery |
| Decoration company | Service publication, selected service request, quote revision and acceptance, completion without stock, customer rating | Multiple real services and media |
| Electronics | Product browsing and existing inventory and retail tests, store-only rendering | Deployed inventory and CDN |
| Foundation | Opt-in visibility, contact isolation and no commercial tabs | Real profile presentation and device checks |
| Training | Fixed-price purchase, mixed services and events rendering, invitation-only free workshop tested separately | Paid workshop and private training in one tenant |
| Mixed | Concurrent Store, Services and Events tabs in React fixtures and separate backend workflows | End-to-end browser validation against PostgreSQL |

## Limitations

No automated payment gateway or new digital-file delivery. Reservations remain until cancellation or payment, so unpaid seats can remain unavailable. No multiple tickets per buyer, seat maps, per-tier limits, automatic refunds, in-app camera scanning. Unpublishing stops discovery and new registrations, without cancelling existing admissions. The event list is capped at 100, services at 200 and ratings at the latest 100. Profile gallery uses published service and event images and the portfolio link. Ratings have no written comments. Public hours are limited to active retail branches. Scheduling checks availability and requires merchant confirmation. No load testing, live credentials, production database, deployed Salesforce changes or live payment tests were used.


## Editing upcoming events

Flyway V56 adds an event revision counter for stale edit detection. From Merchant Portal → Events choose Edit on a future draft or published event. Saving preserves publication and existing private invitation links if the event stays private. After the first registration the admission types, prices and registration mode are locked. Capacity cannot fall below the reservation count. Times are edited in the operator’s local time and displayed in the original event zone. Communicate schedule and venue changes to attendees separately.
