# Deploying WebMall to Railway (and later AWS)

Scope: **Merchant Portal** (React) + **Backend** (Spring Boot) + the **existing Railway PostgreSQL**.
Nothing else (corporate site, marketplace, customer portal) is deployed from this document.

> Status: everything below was validated locally with Docker (see "What was verified"). It has **not** been
> deployed to Railway by the author; follow the steps and tick the checks in section 8.

## 1. Architecture

```
Browser ──HTTPS──▶ Merchant Portal (nginx, public domain)
                        │  /            static React build, SPA fallback to index.html
                        │  /webmall/api/ ──HTTP, private network──▶ Backend (Spring Boot, NO public domain)
                                                                        │ JDBC, private network
                                                                        ▼
                                                              Existing Railway PostgreSQL
```

* Three independent Railway services in one project / one environment. No Docker Compose on Railway.
* The browser only ever talks to the portal's HTTPS domain. nginx forwards `/webmall/api/*` to the backend over
  Railway's private network, so there is **no CORS**, no backend public URL, and `/actuator` is never reachable
  from the internet.
* The same two images run unchanged on AWS (ECS/Fargate + RDS): only the environment variables change.

| Service | GitHub repository | Root directory | Builder | Dockerfile | Build context |
|---|---|---|---|---|---|
| `webmall-backend` | `Girbs/webmall-backend` | `/` (repo root) | Dockerfile | `Dockerfile` (auto-detected) | repo root |
| `webmall-merchant-portal` | `Girbs/webmall-marchand` | `/` (repo root) | Dockerfile | `Dockerfile` (auto-detected) | repo root |
| `Postgres` | (already provisioned) | - | - | - | - |

Both repositories are standalone, so no monorepo root directory or watch paths are needed. The service **names**
matter: they become the private DNS names (`<name>.railway.internal`). The examples use `webmall-backend`;
if you name it differently, change the references below.

## 2. Backend service (`webmall-backend`)

**Settings tab**

| Setting | Value |
|---|---|
| Source repo / branch | `Girbs/webmall-backend` / `main` |
| Root directory | `/` |
| Builder | Dockerfile (Railway uses it automatically; look for "Using detected Dockerfile!" in the build log) |
| Start command | leave empty (the image's `ENTRYPOINT` starts the JVM) |
| Healthcheck path | `/actuator/health` |
| Healthcheck timeout | `300` (default; first start runs the Flyway migrations) |
| Networking | **Do not generate a public domain.** Private networking only |
| Wait for CI | enable (GitHub Actions must pass before a deploy) |

**Variables tab** (replace `Postgres` with your database service's exact name if it differs)

| Variable | Value | Notes |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `postgres` | Already the image default; set it anyway so it is visible. Never `dev` unless you read section 9 |
| `DB_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}` | Private network. Check that `PGHOST` ends in `.railway.internal` (else use `${{Postgres.RAILWAY_PRIVATE_DOMAIN}}`) |
| `DB_USERNAME` | `${{Postgres.PGUSER}}` | Service reference, not a copied value |
| `DB_PASSWORD` | `${{Postgres.PGPASSWORD}}` | Service reference. Never paste the real password |
| `PORT` | `8090` | Railway injects its own `PORT` if you omit it; fixing it makes the portal's `BACKEND_UPSTREAM` predictable |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `framework` | Spring honours `X-Forwarded-*` from the portal's nginx |
| `WEBMALL_CORS_ALLOWED_ORIGINS` | optional | Only if a browser calls the backend directly (not the Railway setup) |
| `SKIP_TESTS` | optional `true` | Skips the tests inside the Docker build (CI already ran them) if the Railway builder runs short of memory |
| `JAVA_OPTS` | optional | Default `-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` |

Do **not** set `DATABASE_URL` / `DATABASE_PUBLIC_URL`: they are `postgresql://` URLs, which JDBC cannot use.

**Fastest way to enter the variables: Raw Editor** (Variables tab, `{ } Raw Editor`). Paste this whole block, check
that no value is empty, then click Deploy. The `${{ }}` references are resolved by Railway; they must stay literal:

```
SPRING_PROFILES_ACTIVE=postgres
PORT=8090
SERVER_FORWARD_HEADERS_STRATEGY=framework
DB_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
DB_USERNAME=${{Postgres.PGUSER}}
DB_PASSWORD=${{Postgres.PGPASSWORD}}
```

**If the Postgres service has no Variables tab** (newer Railway UI): username and password are under
Postgres → Settings → Connection, but host, port and database name are not shown. Read them in Postgres → Console:

```
echo "$PGHOST $PGPORT $PGDATABASE"
psql -c "SELECT datname, pg_size_pretty(pg_database_size(datname)) FROM pg_database WHERE NOT datistemplate;"
psql -d "$PGDATABASE" -c '\dt'
```

A fresh Railway Postgres lists `postgres` and `railway` at about 7.7 MB each (empty) and `\dt` prints "Did not find any
relations". In that case the literal values are `DB_URL=jdbc:postgresql://postgres.railway.internal:5432/railway`,
`DB_USERNAME=postgres`, and `DB_PASSWORD` copied with the copy icon (then **Seal** it). Use a reference such as
`${{Postgres.PGPASSWORD}}` only if the `${{` autocomplete in the backend's Variables tab offers it.

Replace `Postgres` with the database service's exact name. After saving, a correct reference is displayed as
`${{Postgres.PGUSER}}` (or its resolved value when you reveal it), **never** as `<empty string>`.
Also delete `WEBMALL_CORS_ALLOWED_ORIGINS=http://localhost:3001` if you added it: it is only a local default and is not
needed behind the portal's proxy.

## 3. Merchant Portal service (`webmall-merchant-portal`)

**Settings tab**

| Setting | Value |
|---|---|
| Source repo / branch | `Girbs/webmall-marchand` / `main` |
| Root directory | `/` |
| Builder | Dockerfile (auto-detected) |
| Start command | leave empty (nginx image entrypoint) |
| Healthcheck path | `/nginx-health` |
| Healthcheck timeout | `300` (default) |
| Networking | **Generate a public domain** (`*.up.railway.app`), or attach your custom domain |
| Wait for CI | enable |

**Variables tab**

| Variable | Value | Notes |
|---|---|---|
| `BACKEND_UPSTREAM` | `${{webmall-backend.RAILWAY_PRIVATE_DOMAIN}}:8090` | host:port of the backend, no scheme. Port = the backend's `PORT` |
| `PORT` | (leave unset) | Railway injects it; nginx listens on it (IPv4 and IPv6) |
| `REACT_APP_API_BASE_URL` | **leave unset** | Build-time only and public. Unset = relative `/webmall/api/v1` through nginx. Never put a secret in a `REACT_APP_*` variable |
| `DNS_RESOLVER` | (leave unset) | Defaults to the container's `/etc/resolv.conf`, which is Railway's private resolver |

Static serving (all in `nginx/default.conf.template`, rendered at start-up from `PORT` / `BACKEND_UPSTREAM`):

* `/static/*` is served with `Cache-Control: public, immutable`, 1 year (fingerprinted files); a missing asset is a real 404.
* `/index.html` is never cached, so a new deploy is picked up on the next load.
* Any other path (`/orders/12`, `/inventory/stock`, ...) falls back to `index.html`, so refreshing or opening a
  React Router URL directly never returns 404.
* `/webmall/api/*` is the only path proxied to the backend; the backend host is re-resolved every 10 s, so
  redeploying the backend never requires restarting the portal.
* Dotfiles are denied; `server_tokens off`; the usual security headers are set.

## 4. Database

* Do **not** add another Postgres. Keep using the existing service; reference it with `${{Postgres.*}}`.
* Backend to database traffic uses the private hostname (`*.railway.internal`), not the public TCP proxy.
* **Before the first deploy, take a backup** (Railway: Postgres service, Backups, or `pg_dump` through the public URL).
  On start-up the backend:
  1. runs Flyway `V1..V11` (`db/migration`) with `baseline-on-migrate=true`, `baseline-version=0`. They create
     tables / indexes / constraints, insert the reference product categories (`V5`), and run two statements in `V7`
     against objects that same script creates or alters (one `UPDATE stock_level`, one check-constraint swap).
     There is no `DROP TABLE`, `TRUNCATE` or `DELETE`;
  2. lets Hibernate (`ddl-auto=update`) add missing tables / columns for the legacy `company` / `inventory`
     entities. `update` never drops or rewrites existing data.
* If the Postgres service already holds tables with the same names as the migrations create, `V1` fails and the
  deploy stops *before* serving traffic; nothing is dropped. Use an empty database or a dedicated schema.
* Tests never touch Railway: they run against in-memory H2.

## 5. Step by step

1. Merge/push the changes of both repositories to GitHub (this was not done for you).
2. In the Railway project, **New, GitHub Repo, `Girbs/webmall-backend`**. Rename the service `webmall-backend`.
3. Variables tab: add the variables of section 2 (use the Raw Editor, paste, **review** before Deploy).
4. Settings: healthcheck path `/actuator/health`; **do not** create a public domain; enable Wait for CI.
5. Deploy. In the build log look for `Using detected Dockerfile!`; in the deploy log for
   `Successfully applied 11 migrations` (or `Schema "public" is up to date`) and `Started WebmallApplication`.
6. **New, GitHub Repo, `Girbs/webmall-marchand`**. Rename `webmall-merchant-portal`.
7. Variables: `BACKEND_UPSTREAM=${{webmall-backend.RAILWAY_PRIVATE_DOMAIN}}:8090`.
8. Settings: healthcheck path `/nginx-health`; Networking, Generate Domain; enable Wait for CI. Deploy.
9. Open the portal's URL and run the checks in section 8.

## 6. GitHub and CI/CD

* Each repository has one workflow, `.github/workflows/ci.yml`: backend = `./mvnw verify` on Java 17 + Docker
  build; portal = `npm ci`, tests, production build with `CI=true` + Docker build. Nothing deploys from Actions.
* **Railway deploys from its own GitHub integration** (push to `main`). With "Wait for CI" enabled it waits for the
  workflow, so there is exactly one deployment pipeline. Add branch protection requiring the `CI` checks.
* No Bitbucket pipeline, `bitbucket-pipelines.yml` or Bitbucket remote exists in either repository (verified on
  the working tree and across all commits); both remotes already point to GitHub.


## 7. What was verified (locally, Docker Desktop)

| Check | Result |
|---|---|
| `./mvnw verify` (backend) | 113 tests, 0 failures (110 existing + 3 new health tests) |
| `npm test` / `npm run build` with `CI=true` (portal) | 13 suites / 121 tests pass; build compiles without warnings |
| Backend image build (multi-stage, tests run inside) | OK, 471 MB, non-root user, JRE only |
| Portal image build | OK, 82 MB, unprivileged nginx |
| Backend on throw-away Postgres 17 and 18 containers (Railway runs `postgres-ssl:18`) | Flyway applied V1..V11, started in about 3.3 s, container `healthy` |
| Restart on the migrated database | `Schema "public" is up to date. No migration necessary.` |
| Missing `DB_*` variables | start-up fails; no silent fallback to localhost, H2 or a default password |
| Portal `PORT=4567` / `8081` | nginx listens on it (IPv4 + IPv6), container `healthy` |
| Deep links `/`, `/orders`, `/inventory/receptions/12/edit` | HTTP 200 `index.html`; missing `/static/*.js` = 404; `/.env` = 403 |
| Portal to backend through the proxy | `/webmall/api/v1/health` = `{"status":"UP"}`; `/merchants/me/session` reached the backend (401 without auth, 200 with the dev profile) |
| Portal with a dead backend | portal stays up and healthy; API calls return 502 |
| CORS preflight | allowed origin 200, foreign origin 403 |
| `/actuator/*` other than health | 404 on the backend; not proxied by the portal |

Not verified: an actual Railway build/deploy, Railway's private DNS (IPv6) resolution, TLS at Railway's edge.

## 8. Post-deploy checks

1. Backend deploy log: `Successfully applied N migrations` or `up to date`, then `Started WebmallApplication`.
2. Portal URL loads. Reload on a deep link (e.g. `/inventory/stock`): no 404.
3. `https://<portal-domain>/nginx-health` returns `ok`.
4. `https://<portal-domain>/webmall/api/v1/health` returns `{"status":"UP"}` (proves portal to backend).
5. `https://<portal-domain>/actuator/health` must **not** return JSON (it falls through to the SPA's HTML).
6. **Expect the portal to show "No signed-in merchant user" (HTTP 401).** See section 9.

## 9. Known limitation: authentication

Real authentication does not exist yet (by design at this stage). The merchant API (`/webmall/api/v1/merchants/me/**`)
identifies the caller through `MerchantContextResolver`, and the only implementation is the **mock** resolver,
enabled solely by the `dev` profile together with demo seed data. With `SPRING_PROFILES_ACTIVE=postgres` the API
answers 401 for every merchant call, so the portal loads but shows its "not signed in" screen.

Options (decision needed from you; none was applied):

* **Production-like (default here):** keep `postgres` only. Deploy works, health checks pass, the UI shows the 401
  screen until real authentication is added.
* **Demo/staging only:** `SPRING_PROFILES_ACTIVE=postgres,dev` gives mock sign-in plus demo data. Then **anyone with
  the URL is signed in as the demo owner** and demo rows are written to the database. Use it only on a database
  dedicated to demos, never on production data. `MockAuthGuard` refuses to start if
  `prod`/`production`/`live`/`staging` is also active.


## 10. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Build: cache mount id must be prefixed `s/<service id>` | A cache mount was added to a Dockerfile. Railway requires `--mount=type=cache,id=s/<service id>-<path>,target=<path>`; the Dockerfiles intentionally have none |
| Build killed / `Killed` during Maven | Out of build memory. Set `SKIP_TESTS=true` on the backend service (CI already runs the tests) |
| Backend: `claims to not accept jdbcUrl, ${DB_URL}` | `DB_URL` is missing on the service, or the reference is mistyped |
| Backend: `Database configuration is unusable for the 'postgres' profile: DB_URL ...; DB_USERNAME ...` | The start-up check names each unusable variable and why; values are never printed. `is not set`: the variable never reached the container. `is empty`: it exists but has no value. `contains an unresolved ${...} reference`: a Railway reference was not substituted (wrong service or variable name). `starts with postgresql://`: the `DATABASE_URL` format was pasted; JDBC needs `jdbc:postgresql://<host>:<port>/<database>`. `is wrapped in quotes or contains spaces`: re-type it without quotes. The message ends with `This container: service=..., environment=...; variables named like DB*/PG*...: ...` (names only). Compare that with the service and environment you edited: if they differ you are editing another service, and if the list is empty the variables were deleted, never saved, or are saved but not yet deployed (Railway shows a pending-changes banner and the new values apply only after Deploy). A name with a space or other invalid character (for example `DB_URL ` with a trailing space) is dropped by `sh` before Java starts, so it cannot appear in that list either: delete the variable and add it again. Fix the named variables, then Deploy. An older image reports `has no host, port or database name`, which means the URL was `jdbc:postgresql://:/` because its references resolved to nothing |
| Public domain shows "Not Found - The train has not arrived at the station" | Railway's edge page: nothing healthy is serving the domain. Check the backend's latest deployment: a crash loop (every start fails within seconds) never becomes active. Read its log; the first `Caused by:` or `Database configuration is unusable` line names the cause |
| Backend: `claims to not accept jdbcUrl, jdbc:postgresql://:/` (older images, many `JDBC URL invalid port number` warnings) | Same cause as the row above, reported less clearly |
| Backend: `UnknownHostException` for the database's `.railway.internal` host (Flyway retries once a second, then "The connection attempt failed", SQL state 08001) | The `DB_URL` is well formed, but the backend container cannot resolve the database's private name. The cause is **not established**; tell the cases apart in this order. (1) In Postgres → Console run `getent hosts "$PGHOST"`. An address means the name exists, so the problem is on the backend side (step 2). No output means the database's own private DNS entry is missing: redeploy the Postgres service and repeat. (2) The backend and the database must be in the same Railway project **and** the same environment (environment selector at the top of the canvas); private names do not cross either boundary. (3) The host in `DB_URL` must equal `$PGHOST` exactly. (4) Still failing: send Railway support the error and both service names. Last resort only: enable Public Access on the database, use its proxy host and port with `?sslmode=require`, and remove it once private networking works (egress is billed and the database port is reachable from the internet) |
| Backend: connection refused to the database host | The name resolves but nothing answers: the database is stopped or crashed, or the port in `DB_URL` is not the database's `PGPORT` |
| Backend: `password authentication failed` | `DB_USERNAME` / `DB_PASSWORD` do not reference the Postgres service, or the password was regenerated; redeploy |
| Backend: Flyway `relation "merchant" already exists` | The target database holds unrelated tables with these names. Use a new database/schema. Nothing is dropped |
| Healthcheck "service unavailable" | Backend path must be `/actuator/health` and the app listens on `PORT`; portal path is `/nginx-health` |
| Portal shows 502 on API calls | `BACKEND_UPSTREAM` wrong: it must be `host:port`, no `http://`, port equal to the backend's `PORT` (8090) |
| `Invalid CORS request` (403) on POST/PUT | The browser sent an `Origin` the backend does not allow. Use the same-origin proxy (leave `REACT_APP_API_BASE_URL` unset) or add the portal origin to `WEBMALL_CORS_ALLOWED_ORIGINS` |
| Page refresh gives 404 | Not possible with this image (SPA fallback); a different service or a stale deploy is serving the domain |
| Portal says "No signed-in merchant user" | Expected without authentication, see section 9 |

## 11. Moving to AWS (ECS Fargate + ECR + RDS)

* **Images:** the two Dockerfiles are the artifacts. Build in GitHub Actions, push to ECR, deploy to ECS. Nothing in
  the source depends on Railway; only environment values change.
* **Database:** RDS PostgreSQL, `DB_URL=jdbc:postgresql://<rds-endpoint>:5432/<db>`. Put `DB_USERNAME` / `DB_PASSWORD` in
  Secrets Manager and inject them through the task definition `secrets`. Keep Flyway on; run migrations as a one-off
  task before scaling above one backend task.
* **Networking:** portal behind an ALB (TLS via ACM); backend in private subnets behind an internal ALB or Cloud Map;
  `BACKEND_UPSTREAM=<internal-alb-dns>:8090`. nginx takes its resolver from `/etc/resolv.conf` (the VPC resolver) and
  keeps the ALB's `X-Forwarded-Proto`, so no change is needed.
* **Health checks:** target groups: backend `/actuator/health`, portal `/nginx-health`. Both images also define a
  Docker `HEALTHCHECK`.
* **Ports and users:** both honour `PORT`; both run as non-root. A read-only root filesystem was not tested for the
  portal image; the infrastructure repo's prod overlay shows the tmpfs mounts nginx-unprivileged needs
  (`/tmp`, `/var/cache/nginx`, `/etc/nginx/conf.d`).
* **Shutdown:** `server.shutdown=graceful` is on; set the ECS `stopTimeout` to at least 30 s.
* **Deploys:** replace Railway's GitHub trigger with a workflow that builds, pushes to ECR and runs
  `aws ecs update-service`; keep `ci.yml` as the gate. Never run two pipelines for the same environment.

