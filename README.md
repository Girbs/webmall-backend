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

Requires JDK 17+ (no Maven install needed, the wrapper is included).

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

* **Default:** in-memory H2, zero setup. Data is lost when the app stops.
* **PostgreSQL:** create an empty database (default name `webmall`), then start with the `postgres` profile:

  ```bash
  ./mvnw spring-boot:run -Dspring-boot.run.profiles=postgres
  # or: java -jar target/webmall-0.0.1-SNAPSHOT.jar --spring.profiles.active=postgres
  ```

  Defaults can be overridden with the environment variables `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`
  (defaults: `jdbc:postgresql://localhost:5432/webmall`, `postgres`, `admin`).

## CORS

Browser calls from `http://localhost:3000` are allowed. Change `webmall.cors.allowed-origins` in
`src/main/resources/application.properties` (comma separated) for other origins.
# webmall-backend
