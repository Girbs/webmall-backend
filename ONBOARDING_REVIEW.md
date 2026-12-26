# Webmall onboarding and sign-in review

Reviewed backend a0c8a81, portal 09d1eeb and Salesforce 7877a46. Scope includes source review, local regression tests and a read-only record check in webmalldev. No credentials were tested, messages sent or production settings changed. This is not a penetration test or a compliance certification.

**Release decision** — Pause onboarding of additional real merchants until the integration secrets and environment boundary are addressed. The tested owner journey works. Password-only access, especially to the cross-company directory, and incomplete recovery make a wider rollout risky.

## Immediate containment

1. Salesforce administrator and backend operator — WebmallBackendService.cls lines 3 and 104–132 embed a provisioning credential and route sandbox requests using the portal label. The checked-in CustomLabels.labels-meta.xml points at the production Railway portal. WebmallDocuSignService.cls lines 38–44 contain a separate HMAC key literal distinct from the placeholder. Treat both as exposed. Inventory consumers, replace the keys at their issuers, cut over to scoped credentials and revoke old values. Use per-environment Salesforce Named/External Credentials for outbound calls and protected, runtime-accessible secret storage for inbound verification. Review repository access, deployment artifacts and integration history. Verify separation using a dedicated staging company and database. Confirm that no sandbox job changes production. Review existing test records without deleting real merchant history.
2. Salesforce developer — WebmallDocuSignWebhook.cls line 38 logs the signed request body. Remove the body and retain only minimal event identifiers and outcomes. Restrict access to existing logs and review retention. Check proxy and monitoring redaction of /access/* as well as credentials and email content. The nginx activation route already suppresses its own access logs.
3. Platform operator — Require a second factor for the cross-company directory before wider access, preferably via an existing identity provider. This would expand the prior password-only scope and needs a separate decision. Until then limit access to authorized operators through an access-controlled gateway. Check that direct backend access cannot circumvent that gateway. Confirm bootstrap credentials were removed after setup.

## Before expanding the pilot

| Priority | Evidence and consequence | Corrective work and acceptance test |
|---|---|---|
| High | WebmallPartnerOnboardingQueueable.cls lines 55–61 and 166–185 expose a status check. No automatic caller was found in source. The activated test account still showed Invite Sent in webmalldev. | Schedule bounded reconciliation using the existing status operation. Confirm activation reaches Active without sending another invitation. Recheck status before writing so paused or suspended accounts remain restricted. Verify that suspending a partner in Salesforce also results in the intended backend access decision. |
| High | OpportunityTriggerHandler.cls lines 72–73 react to the transition to Completed. The downstream job uses the primary or oldest contact role. The transition alone does not establish that the selected recipient is the approved signer. | Confirm Salesforce permissions, approval rules and the envelope-to-signer mapping. Test changed contacts, missing roles, manually edited status, duplicate events and out-of-order events. Hold ambiguous records for review. |
| High | MerchantSessions.java and PlatformController.java use per-process minute counters. The platform budget is shared across all attempts. Servlet sessions are local. | Combine per-account and source limits with edge controls, alert on sustained failures, test multiple replicas and explicitly configure session affinity or a shared session store. Verify private origin access and trusted forwarding. |
| High | No merchant forgotten-password, authenticated password change or owner recovery journey was found. Registration retry cannot recover activated accounts. | Implement separate single-use recovery with generic responses, expiry, throttling, password screening, session revocation and notification. Provide an independently verified platform recovery procedure. Test expired and reused links and revocation across sessions. |
| High | PlatformController and MerchantSessions use the same servlet session and invalidate it on a new login. Merchant access is restricted to exactly one owner membership. UserService can create employees who cannot sign in through that path. | Document single-owner scope. Separate privileged and merchant sessions if concurrent use is needed. Introduce verified invitations and explicit authorized company selection before enabling employees or multiple businesses. Never associate solely by email. |
| Medium | Queueable errors are primarily debug logs. Invite Sent records email acceptance. A blank status can mean multiple failures. | Create a durable work queue using existing Salesforce reporting or monitoring. Track opportunity, stage, outcome, retry count, timestamps and correlation ID. Distinguish delivery failures from pending activation. Provide controlled resend, revoke and recovery with an audit trail. Test lost responses and email acceptance followed by status-write failure. |
| Medium | Backend sessions expire, while the portal loads initial identity in SessionContext.js. The API client propagates later 401s as ordinary errors. | Clear sensitive workspace state and offer sign-in after expiry. Test idle tabs, logout, browser back, switching companies and expired sessions during a sale. Never replay a write automatically. |

## Controls to preserve

- CompanyService uses transactions. AccessLinkService checks Salesforce references, serializes provisioning and uses versioned replacement. Owner access is derived from server-side membership.
- Random 32-byte invitations are stored as hashes. The default lifetime is 24 hours. Activation locks and rechecks the invitation and clears it on success. Opening the link does not authenticate the browser.
- Argon2id password encoding, a 15-character activation minimum and compromised-password screening are implemented. Screening outages can block activation and require actionable retry messaging.
- HTTPS checks, Secure/HttpOnly/SameSite Strict cookies, session rotation, 15-minute idle and eight-hour absolute limits are implemented. Merchant requests recheck company, identity, revision and permissions.

## Verification

138 backend tests and 66 portal tests passed locally. Salesforce tests were not rerun. The one sandbox status observation does not rule out delayed automation. Live edge policy, credential validity, Salesforce field permissions, session affinity, external log retention, email infrastructure and production deployment parity were not verified.

Reference guidance: [OWASP Authentication Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html) and [NIST SP 800-63B-4](https://pages.nist.gov/800-63-4/sp800-63b.html).
