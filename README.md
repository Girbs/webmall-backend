# WebMall Backend

Single Spring Boot 3.3 / Java 17 application (monolith). It contains two modules in one codebase:

| Package                 | Purpose                             | Base path                                                                         |
|-------------------------|-------------------------------------|-----------------------------------------------------------------------------------|
| `com.webmall.company`   | Companies and branches              | `/webmall/api/v1/company`, `/webmall/api/v1/branche`                              |
| `com.webmall.inventory` | Products, categories, receiving orders | `/digimall/apiv1/product`, `/digimall/apiv1/productCategory`, `/webmall/apiv1/receiving-order` |

There is no service discovery, config server, API gateway or inter-service HTTP call anymore: the branch service
reads receiving orders by calling the inventory service directly in-process.

The merchant portal's modules (merchant, location, identity, catalog, stock, receiving) are described in
`docs/merchant-portal-architecture.md`. Inventory there covers goods receptions with landed cost, weighted-average
valuation, in-transit transfers and reserved units (ADR-9). Its tables are created by Flyway (`V4` to `V7`).

Other endpoints: `GET /webmall/api/v1/health` (used by the front end) and `GET /actuator/health`.

## Run

Requires JDK 17 or newer (no Maven install needed, the wrapper is included). CI and the Docker image use 17. The build refuses an older JDK with a clear message. Byte Buddy is pinned in the pom so the tests also run on JDK 24 and newer (audit F-15).

```bash
./mvnw spring-boot:run
```

The API listens on **http://localhost:8090**, which is the port the React front end proxies to
(`"proxy"` in `corporatewebsite/package.json`).

Or build and run the jar:

```bash
./mvnw clean package
java -jar target/webmall-0.0.1-SNAPSHOT.jar
```

### Port 8090 already in use? Kill it and rerun

If a previous run is still alive (a closed terminal, a crashed IDE session), startup fails with
`Web server failed to start. Port 8090 was already in use.` Stop the process that holds the port, then start again.

**macOS / Linux**

```bash
# 1. See what is listening on 8090 (the PID is in the second column)
lsof -nP -iTCP:8090 -sTCP:LISTEN

# 2. Stop it (asks the process to shut down cleanly)
lsof -ti tcp:8090 -sTCP:LISTEN | xargs kill

# 3. Still listening after a few seconds? Force it
lsof -ti tcp:8090 -sTCP:LISTEN | xargs kill -9

# 4. Rerun the app
./mvnw spring-boot:run
```

If step 1 prints nothing, the port is already free and the error came from somewhere else.

**Windows (Command Prompt)**

```bat
netstat -ano | findstr :8090
taskkill /PID <pid> /F
mvnw.cmd spring-boot:run
```

Replace `<pid>` with the last column of the `LISTENING` line.

If the backend is running in Docker, do not `kill` the port (that is Docker's own process). Stop the container with
`docker compose -p webmall down` from `../webmall-infrastructure` instead; the merchant portal README (section 1a)
has the full command to start it again.

## Database

* **Default (no profile):** the `dev` profile with in-memory H2, mock sign-in and demo data. Zero setup; data is lost
  when the app stops.
* **PostgreSQL:** create an empty database, then start with the `postgres` profile and **all three** connection
  variables. There are no defaults (no localhost, no password), so a missing variable stops the start-up:

  ```bash
  export DB_URL=jdbc:postgresql://localhost:5432/webmall DB_USERNAME=<user> DB_PASSWORD=<password>
  ./mvnw spring-boot:run -Dspring-boot.run.profiles=postgres,dev   # dev adds mock sign-in + demo data
  ```

  `.env.example` lists every variable. Flyway applies `db/migration` on start-up (additive; it never drops data).
* **Docker image:** runs the `postgres` profile and never falls back to H2 or `dev`. Deploying to Railway:
  see [DEPLOYMENT.md](DEPLOYMENT.md).

## Health

`GET /actuator/health` (database included, no details) is the container / platform health check;
`GET /webmall/api/v1/health` is the lightweight check used by the front end. No other actuator endpoint is exposed.

## CORS

Allowed origins come from `WEBMALL_CORS_ALLOWED_ORIGINS` (comma separated; default `http://localhost:3000,http://localhost:3001`).
Not needed when the Merchant Portal proxies `/webmall/api/` itself (same origin), which is the Railway setup.
# webmall-backend
