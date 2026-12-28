# Merchant provisioning and activation

## Rollout

1. Pause Salesforce onboarding and drain queued invitations. Back up PostgreSQL under restricted access. Retire old app instances before applying Flyway V27. An older binary can still grant permanent access and is unsafe to roll back to.
2. Deploy the backend with `SPRING_PROFILES_ACTIVE=postgres`, mock authentication disabled, `SERVER_FORWARD_HEADERS_STRATEGY=framework`, a fresh private `WEBMALL_PROVISIONING_SECRET` (32 random bytes encoded as base64url or hex) and optionally `WEBMALL_ACTIVATION_TTL=24h`. The database and backend must only be reachable from trusted infrastructure. Use TLS between services when crossing trust boundaries. Never use the dev profile for real invitations.
3. Serve the portal and API through one public HTTPS origin. Set `BACKEND_UPSTREAM` on nginx to the backend host and port. Leave `REACT_APP_API_BASE_URL` empty. Require TLS at the edge, sanitize forwarded headers before nginx, enable HSTS and throttle activation requests at the edge. Do not allow untrusted direct access to the forwarded-header listener. The public origin must have a valid certificate.
4. Configure Salesforce Named Credential `WebmallBackend` with the HTTPS API origin (no path), linked to an External Credential with a dedicated named principal. Configure its Authorization header as Bearer plus the protected secret, disable automatic Authorization generation and grant principal access only to the queue execution identity, including the DocuSign automation context. Verify this identity supports Named Credentials in the target org. Rotate both sides together with the queue paused. No OAuth issuer or client-credentials resource server is configured in this repository.
5. Set custom label `WebmallMerchantPortalBaseUrl` to the verified public portal origin for this environment before deploying the label. Never use Railway private DNS for an email. Deploy the updated Apex, tests and both bodies of the existing Webmall Partner Welcome template. Verify the active template, org-wide sender, sender permissions and email deliverability. Disable click tracking, URL rewriting, debug tracing of callout payloads, email activity capture, request and response body logging and session replay. Restrict mailbox access.
6. Verify that all CDN, Railway, WAF and APM layers suppress or redact the entire `/access/*` path before logging. The initial URL necessarily reaches the HTTPS edge. If the provider cannot suppress path logs, do not enable real invitations until a redacting front door or an approved fragment-based URL is available. Nginx suppresses invitation logs and React replaces the address with `/access`. Reopen the original invitation after a refresh.
7. Allow outbound HTTPS to api.pwnedpasswords.com and review the data-processing policy. Screening uses the padded range API with only the first five hexadecimal SHA-1 characters. No password, complete digest or user data is sent. An unavailable or malformed service response blocks activation without consuming the invitation. Password storage uses Spring Security Argon2id with 19 MiB, two iterations, one lane and a random salt.
8. Run a controlled sandbox agreement through the real Named Credential and a test mailbox before enabling production. Configure a scheduled Salesforce Flow for Completed Opportunities with Account Partner Status Invite Sent. Pass Opportunity IDs to **Check Webmall partner activation**. It reads the backend status and changes only Invite Sent to Active. This is polling, not an immediate callback. Avoid overlapping Flow executions.

## API

All routes below use POST on `/webmall/api/v1` over HTTPS. Integration operations require `Authorization: Bearer <secret>`, `X-Salesforce-Account` and `X-Salesforce-Contact` (18-character Account and Contact IDs). Use one trusted Salesforce org per deployment. The Account is the unique provisioning key. The initial contact and owner email must match on retries. An email collision alone never links identities.

### /merchants

Send the existing JSON body. Required strings and enum names use the existing mapper. The three channel flags are booleans and at least one must be true. Registration number, tax ID and phone are optional.

```json
{
  "legalName": "Example Ltd", "displayName": "Example",
  "merchantType": "ENTERPRISE", "businessCategory": "RETAIL",
  "email": "partner@example.com", "phone": null, "registrationNumber": null, "taxId": null,
  "country": "CA", "currency": "CAD", "timezone": "America/Toronto",
  "sellsOnline": true, "sellsInStore": false, "offersServices": false,
  "ownerFullName": "Example Partner", "ownerEmail": "partner@example.com"
}
```

HTTP 201 on success, including idempotent replay. Illustrative first response follows. Treat the token as a secret.

```json
{
  "success": true, "created": true, "companyId": 101, "userId": 201,
  "activationRequired": true, "activationToken": "<43 case-sensitive base64url characters>",
  "activationTokenExpiresAt": "2027-01-02T12:00:00Z", "invitationVersion": 1
}
```

The company, default headquarters, owner identity, company-wide Standard Company Owner permission set membership and invitation commit together. Owner permissions already cover all branches. There is no customer or redundant employee role. Normal replays return created=false without a token. Pending responses include the current version. Activated responses omit invitation fields and return activationRequired=false. Discard any malformed response. The old accessUrl and flattened company information have been retired.

* Replace an outstanding invitation with the same body and headers plus `X-Replace-Invitation: <current invitationVersion>`. A stale version fails with 409. Only the replacement can be used.
* `/merchants/invitations/status` takes the integration headers, no body, and returns HTTP 200 with the replay response. It never creates a company or issues a secret.
* `/merchants/invitations/revoke` takes the integration headers and current version header, no body. HTTP 204 clears the digest and expires the invitation.
* HTTP 400 indicates invalid input. HTTP 401 indicates failed authentication, insecure transport or a restricted identity. HTTP 409 requires review of identity or invitation state. Retry transient failures using the existing bounded queue. Never log payloads or links.

### Portal

Salesforce constructs `<public origin>/access/<encoded token>`. GET only renders the SPA. The portal sends `{"activationToken":"<token>"}` to `/access/resolve` and receives only companyName, merchantName and email. It submits `{"activationToken":"<token>","password":"<password>"}` to `/access/activate` after confirmation. The email is the read-only username. Merchant passwords require 8 Unicode code points and support up to 1024 UTF-16 units. A successful 204 atomically stores the encoded password and clears the SHA-256 invitation digest and expiry. No session is issued. The confirmation links to the merchant portal at /.

For a single activated company owner, POST /webmall/api/v1/merchants/login with JSON email and password over same-origin HTTPS. Use the full registered email including any test alias. A 204 establishes a server session. GET /webmall/api/v1/merchants/me/session resolves the company and permissions from current records. Multiple owner memberships require a future company selector and are refused. POST /webmall/api/v1/merchants/logout with an empty JSON object ends the session. Signing in replaces any existing platform or merchant session in this browser. Use one instance or sticky sessions and edge rate limits as described below.

## Recovery

* A non-null expiry blocks merchant access, including expired or revoked invitations. Administrative suspensions are independent and never cleared by activation. Only an accepted send sets Invite Sent. Acceptance does not establish delivery.
* After fixing a failed send or lost response with blank Partner Status, run `WebmallPartnerOnboardingQueueable.retry(opportunityId)`. For a lost or expired invitation already marked Invite Sent use `WebmallPartnerOnboardingQueueable.resend(opportunityId)`. Both require a Completed agreement. Existing pending invitations are rotated. Activated accounts cannot be reissued through this process.
* V27 drops the legacy UUID column and its index, adds the password hash on app_user and the external IDs, unique digest and expiry on company_user. It marks all previously issued UUIDs expired. Legacy data has no reliable activation history or Salesforce IDs. Reconcile before reissuing. Review only internal identifiers with the following query.

```sql
select id, company_id, user_id, version from company_user
where activation_expires_at is not null and salesforce_account_id is null;
```

Verify the signed agreement, company, original signer, email ownership and identity independently. Do not infer a match by email. A privileged DBA may bind the verified IDs within a transaction using the following parameterized update. Require exactly one affected row, audit the decision and roll back on ambiguity. Do not change status, passwords or permission assignments.

```sql
update company_user set salesforce_account_id = :account, salesforce_contact_id = :contact,
       version = version + 1, updated_at = current_timestamp
where id = :membership and company_id = :company and user_id = :owner and version = :version
  and activation_expires_at is not null and activation_hash is null
  and salesforce_account_id is null and salesforce_contact_id is null
  and permission_set_id in (select id from permission_set where name = 'STANDARD_COMPANY_OWNER' and company_id is null)
  and user_id in (select id from app_user where password_hash is null and identity_provider_id is null);
```

Use the appropriate retry or resend action after reconciliation. Existing unrelated users require a separate verified identity resolution process. Never reset an existing user's credentials to attach a new company.
## Implementation files

The original Opportunity trigger, DocuSign workflow, employee roles and default branch provisioner are unchanged. The changes are listed by repository. The retired resolver is marked as removed.

### webmall-corporate

- `force-app/main/default/classes/OpportunityTriggerHandlerTest.cls`
- `force-app/main/default/classes/WebmallBackendMock.cls`
- `force-app/main/default/classes/WebmallBackendService.cls`
- `force-app/main/default/classes/WebmallBackendServiceTest.cls`
- `force-app/main/default/classes/WebmallDocuSignCompletionQueueableTest.cls`
- `force-app/main/default/classes/WebmallPartnerOnboardingQueueable.cls`
- `force-app/main/default/classes/WebmallPartnerOnboardingQueueableTest.cls`
- `force-app/main/default/classes/WebmallPartnerWelcomeEmailService.cls`
- `force-app/main/default/classes/WebmallPartnerWelcomeEmailServiceTest.cls`
- `force-app/main/default/email/unfiled$public/Webmall_Partner_Welcome_1797882080693.email`
- `force-app/main/default/email/unfiled$public/Webmall_Partner_Welcome_1797882080693.email-meta.xml`
- `force-app/main/default/labels/CustomLabels.labels-meta.xml`

### webmall-main-backend

- `DEPLOYMENT.md`
- `pom.xml`
- `src/main/java/com/webmall/company/api/CompanyRegistrationView.java`
- `src/main/java/com/webmall/company/api/OwnerAccessProvider.java`
- `src/main/java/com/webmall/company/api/RegisterCompanyRequest.java`
- `src/main/java/com/webmall/company/service/CompanyService.java`
- `src/main/java/com/webmall/company/web/CompanyController.java`
- `src/main/java/com/webmall/identity/api/ResolveAccessRequest.java`
- `src/main/java/com/webmall/identity/domain/CompanyUser.java`
- `src/main/java/com/webmall/identity/domain/User.java`
- `src/main/java/com/webmall/identity/repository/CompanyUserRepository.java`
- `src/main/java/com/webmall/identity/security/AccessTokenCompanyContextResolver.java` (removed)
- `src/main/java/com/webmall/identity/security/CompanyContexts.java`
- `src/main/java/com/webmall/identity/service/AccessLinkService.java`
- `src/main/java/com/webmall/identity/service/CustomerService.java`
- `src/main/java/com/webmall/identity/service/OwnerProvisioner.java`
- `src/main/java/com/webmall/identity/web/AccessController.java`
- `src/main/java/com/webmall/shared/security/CompanyContextInterceptor.java`
- `src/main/java/com/webmall/shared/security/CompanySecurityWebConfig.java`
- `src/main/resources/application.properties`
- `src/test/java/com/webmall/identity/service/AccessLinkServiceTests.java`
- `src/test/java/com/webmall/portal/AccessLinkApiTests.java`
- `src/test/java/com/webmall/portal/BranchAndUserApiTests.java`
- `src/test/java/com/webmall/portal/CompanyApiTests.java`
- `src/test/java/com/webmall/portal/IdentityModelTests.java`
- `src/test/java/com/webmall/portal/OrderTaxApiTests.java`
- `src/test/java/com/webmall/portal/PortalApiTestSupport.java`
- `MERCHANT_ACTIVATION.md`
- `src/main/java/com/webmall/identity/service/PasswordScreening.java`
- `src/main/java/com/webmall/shared/security/ProvisioningGuard.java`
- `src/main/resources/db/migration/V27__merchant_activation.sql`

### webmall-marchant

- `nginx/default.conf.template`
- `public/index.html`
- `src/App.js`
- `src/App.module.css`
- `src/api/client.js`
- `src/api/merchantApi.js`
- `src/auth/AccessPage.js`
- `src/auth/AccessPage.test.js`
- `src/auth/SessionContext.js`
- `src/index.js`

## Platform administration

To recover an existing owner account, open /platform/forgot-password and enter the configured owner email. The backend requires WEBMALL_PORTAL_ORIGIN set to the public HTTPS Merchant Portal origin and the existing recovery mail provider and sender. The link expires after 30 minutes. Use the latest email and a new password of at least 15 characters. Reset invalidates previous platform sessions. Never re-enable bootstrap to change an existing password.

Deploy the updated merchant portal and backend together. Open /platform on the public HTTPS portal. The owner can view all companies and branches, including inactive records. Flyway V52 adds the platform audit table. The platform session grants administrative actions without impersonating merchants. No Salesforce credential is needed for these actions.

Select a company name to manage its status, verification, secondary categories and staff access. Company owners are protected from individual membership changes. Use company suspension to block merchant access. Use Assign or Manage in Licenses to set status and local start and expiry times. Leave expiry blank for ongoing access. Renew by editing the existing assignment. Effective now reflects the license window only. Company status and role permissions still apply. Refresh the merchant session to reload navigation. The company page lists the latest 100 administrative changes. Community reports are reviewed separately in the directory.

Before rollout, verify the pinned ID and email belong exclusively to the platform operator. Disable any legacy Salesforce license or governance flows. Existing onboarding stays separate.

1. Use a dedicated, unused owner address. On one backend instance set WEBMALL_PLATFORM_OWNER_EMAIL and set WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD via the secret manager to a unique password from a password manager (15 or more characters). Leave WEBMALL_PLATFORM_OWNER_ID unset. Keep the password in the password manager. Start once against the intended persistent database. The runner screens the password, stores an Argon2 hash and logs the numeric ID. It refuses to overwrite existing accounts. If startup restarts after creation, check the original log before retrying.
2. Remove WEBMALL_PLATFORM_BOOTSTRAP_PASSWORD. Set WEBMALL_PLATFORM_OWNER_ID to that numeric ID, retain the email, and restart the backend. Verify the ID belongs to the dedicated account before pinning it. Removing the ID and restarting disables owner access.
3. Use a single backend instance or session affinity. Session state and the login rate limit are local to the process. Enforce HTTPS at the trusted edge, overwrite forwarding headers, restrict direct backend access and apply edge login rate limits. Sessions expire after 15 minutes idle or 8 hours total. Sign out when finished.

GET /webmall/api/v1/platform/directory requires the owner session. POST /webmall/api/v1/platform/login accepts JSON with email and password. POST /webmall/api/v1/platform/logout accepts an empty JSON object. Both return 204 on success. Keep credentials and cookies out of logs.

### Local platform demo

Build the adjacent webmall-marchant portal with `npm run build`. From webmall-main-backend, use Java 17 and run `./mvnw package` followed by `./local-platform.sh`. The script serves the build at https://localhost:18904/platform with a self-signed localhost certificate. It uses a separate file-backed H2 demo database and binds to loopback. First startup needs internet access for password screening.

Sign in with `platform@demo.webmall.test` and the password in `secrets/local-platform/password`. The generated password is stored in plaintext for local use only. Keep the secrets directory private. Restart with `./local-platform.sh` to reuse the same account. Rebuild the jar after backend changes.

## Merchant password recovery

Deploy V29 through Flyway and publish both the backend and portal. Use a dedicated staging database for testing. Configure these backend environment variables in Railway, never in the React build.

- WEBMALL_PORTAL_ORIGIN — public HTTPS portal origin without a path, for example https://merchant.example.org
- WEBMALL_RECOVERY_FROM — verified sender email address for the selected environment
- WEBMALL_MAIL_PROVIDER — set explicitly to ses in production or resend for quick tests. The dev profile defaults to resend. Other profiles default to ses. Do not enable dev on Railway to select Resend because dev also enables mock authentication.

### Production (Amazon SES)

Set AWS_REGION to the region where you verified the sender. Request SES production access there before sending to unverified recipients. Use the AWS SDK default credential chain with a dedicated sending identity restricted to ses:SendEmail for this verified identity and sender. If using environment credentials, store AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY as Railway backend secrets, plus AWS_SESSION_TOKEN for temporary credentials. Rotate credentials and allow outbound HTTPS to the regional SES endpoint. Do not install the development Resend key here.

### Quick tests (Resend)

Set WEBMALL_RESEND_API_KEY to a restricted sending key for your verified test domain. Allow outbound HTTPS to api.resend.com. Use a separate test portal and database. No AWS credentials are needed.

### Delivery and recovery controls

Allow outbound HTTPS to the existing password screening service. Disable link tracking and message rewriting. Limit mail-provider access and retention since the recipient's message contains the link. Keep request bodies and outbound mail out of logs. Apply per-source edge rate limits to both recovery routes. Only trust forwarding headers from the proxy.

The login page links to /forgot-password. POST /webmall/api/v1/access/forgot-password accepts JSON with email and returns 202 for both known and unknown addresses. Missing origin, sender, SES region or selected Resend key returns 503. AWS credential and provider failures may occur after acceptance. There is no automatic provider fallback. Only an activated single-membership merchant owner is eligible. The configured platform owner is excluded. Use the exact registered address including any plus alias. The local queue is bounded and in memory. A restart can lose a queued request. Check the provider delivery log for acceptance and retry after one minute if needed.

The /reset-password link carries a random token in the fragment and the portal removes it from browser history immediately. A refresh requires reopening the email. Only POST /webmall/api/v1/access/reset-password with token and password consumes it. A new link replaces the old one after a one-minute cooldown. Tokens expire in 30 minutes. Five requests per email per five-minute window per instance are allowed. Password changes revoke old sessions using the existing user revision. A notification failure does not undo the change.

Before rollout use a controlled staging inbox to check delivery, that the full fragment survives mail clients, and that both the old password and a second submission fail. No Salesforce configuration or activation token is involved.
