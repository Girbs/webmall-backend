# WebMall Community

## Run and deploy

1. From webmall-main-backend, use Java 17 and run `./mvnw package`. For PostgreSQL testing, point the existing Spring datasource variables at a fresh, disposable test database and use `./mvnw test -Dtest=CommunityTests,MarketplaceTests`. The tests create and update fixture accounts and inventory.
2. Deploy the backend first. Flyway runs V34__community.sql. Back up the database before the upgrade. The migration adds social tables referencing app_user, company and product. Leave V34 in place when rolling back the frontend.
3. To enable JPEG and PNG uploads, set WEBMALL_COMMUNITY_MEDIA to an absolute path on a persistent private volume writable by the backend. Keep the directory outside public static folders. When unset, upload fields stay hidden. Back up this volume alongside the database. Re-encoded photos and thumbnails use random filenames. Database permissions are rechecked on each media request. The deployment currently requires a shared filesystem across replicas.
4. Use the existing email provider, credentials, WEBMALL_RECOVERY_FROM and WEBMALL_MARKETPLACE_ORIGIN. Personal profiles can opt into generic email alerts for connection requests and messages. Delivery is best effort with a one-hour cooldown per recipient. No provider change is required.
5. From e-com-front-corporate-website/corporatewebsite run `npm ci`, `CI=true npm test -- --watchAll=false --runInBand` and `npm run build`. Deploy the existing Marketplace image with its backend upstream. Use HTTPS and the same-origin API proxy. Forward the trusted scheme and host. Preserve cookies and allow event streams without buffering. Keep the 10 MB proxy request limit.
6. Visit /community as a guest, then sign in as a verified customer or an activated owner. Use a second browser profile to verify connection requests, approval, private content, blocking and notifications. Check company switching with an active online merchant. Confirm that removing a product from sale disables its purchase card.

## Identity and visibility

No automatic enrollment. A person chooses a permanent username before publishing. The existing customer and merchant session resolvers check identity. A merchant owner may choose the current active online company with business=true. The server derives its display name and storefront. The client passes asProfile as an additional stale-tab check. Existing login restrictions apply, including the single-owner-membership restriction.

Private profile details are separate from the post audience. Public posts reveal the author's handle. Selected readers must remain connected. Group membership is an additional requirement for closed groups. Group titles and rules are discoverable. Direct messages require mutual connection. Group chat requires approved membership. Authors can delete content and close the Community profile independently of WebMall commerce. Closing reserves the handle, removes personal profile details and social content, deletes both sides of conversations and closes owned groups. Other members keep their own discussions. The JSON export covers the author's text and relationships and excludes binary media.

## API guide

All paths below are relative to /webmall/api/v1/community. Writes accept JSON. Private responses use no-store.

- GET me, people, summary, blocked, upcoming, export and preferences. POST profile, relationship, preferences and close.
- GET and POST posts. Filter by view, author, circle, id, q and zero-based page. Each request returns up to 15 posts and one batch of eligible public product cards. The For you view prioritizes recent days, follows, connections and engagement. Latest is chronological. Discover prioritizes recent days and engagement.
- POST posts/{id}/edit, delete, mark, pin or report. GET and POST posts/{id}/comments. GET posts/{id}/photos/{slot} and people/{handle}/photos/{slot}.
- GET and POST groups and groups/{id}. POST groups/{id}/moderator. GET and POST groups/{id}/chat. POST groups/{id}/chat/{message}/delete.
- GET and POST messages/{handle}. POST messages/{handle}/{id} for edits, deletion and reactions. GET notifications and updates. POST read. Server-sent events contain only refresh signals. The client reloads authorized data and also polls.
- The existing platform owner session can GET /webmall/api/v1/platform/community/reports and POST /webmall/api/v1/platform/community/reports/{postId} with a JSON boolean field named remove. The decision resolves open reports for that publication. Removal hides it on every read. The audit entry records owner, post and decision.

## Release boundaries

This is an incremental implementation. Keep general release gated on the following work.

- Add object storage, CDN access control, orphan reconciliation, video and document processing, voice and attachment scanning. Filesystem operations and database commits cannot be made atomic across process crashes.
- Add representative permissions beyond owners, broader moderation workflows and UI, account restrictions, durable audit retention, abuse operations and a privacy review. Closing Community does not erase the underlying WebMall identity.
- Move the in-process write throttle and stream fanout to shared infrastructure for multi-instance deployments. Add durable mail delivery, search indexing, bounded exports, cursor pagination, load tests and independent security testing. People, groups, notifications and conversations currently return bounded lists.
- Events support announcements, location, date and responses. Job and service posts are informational. Booking, ticketing, invitations, rich external previews, recommendations based on interests, typing, presence, message requests and archived stories remain open.
- Test the live reverse proxy, multi-browser delivery, real provider delivery, backup restoration and accessible interactions on physical devices before rollout.

## Invitations, discovery and company follows

Deploy V35__community_invitations.sql with the backend before the frontend. Use the same marketplace origin and mail settings as customer verification. No new API keys are required.

- Personal profiles can POST an email to /community/invitations. The invitation lasts seven days with a maximum of ten distinct invitations per sender per rolling day and one delivery attempt per recipient and sender per day after successful submission. The existing mail provider handles delivery. Delivery failures roll back the invitation.
- The link opens /community?view=requests. It carries no credential or email address. The recipient registers or signs in with the invited address, creates a personal Community profile if needed and accepts or declines. The server compares the signed-in account's normalized email digest with the invitation on each read and response. The recipient hash is pseudonymous and must still be treated as personal data.
- Name search uses visible profile display names. Exact email search uses POST /community/people/search for authenticated profiles. The result excludes email addresses. A visible match allows the searcher to associate a known email with a profile. Private profiles retain their connection-only visibility.
- GET and POST /community/stores list and change company follows. An eligible storefront can receive followers before an owner creates a Community profile. At profile creation those follows transfer into the existing social graph.
