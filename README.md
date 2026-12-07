# jWallet API

An educational wallet and transfer API using fictitious BRL amounts. This project is intended for Java and Spring Boot practice and does not process real financial transactions.

## Technologies

- Java 21
- Spring Boot 4.1.1
- Maven Wrapper
- Testcontainers 2.0.5 (PostgreSQL integration tests)
- Spring Web MVC and Bean Validation
- Spring Data JPA / Hibernate
- PostgreSQL 17 (Docker Compose)
- Liquibase 5.0.4 with Hibernate 7 diff generation

## Initial scope

- Create a wallet with an initial fictitious BRL balance.
- Retrieve a wallet and its balance.
- Create a transfer between two wallets.
- Retrieve a transfer.
- List a wallet's transfers with pagination.

PostgreSQL connectivity, Liquibase migrations, JPA repositories, and transactional transfers are configured. Persistence and rollback after a flushed write are verified by integration tests. Transfer idempotency and ordered pessimistic wallet locks are implemented and verified against PostgreSQL. Paginated wallet history is implemented and verified with PostgreSQL.

## HTTP endpoints

| Method | Path | Successful response |
|---|---|---|
| GET | `/wallets` | `200 OK`, array of wallet DTOs |
| POST | `/wallets` | `201 Created`, wallet JSON and `Location: /wallets/{id}` |
| GET | `/wallets/{id}` | `200 OK`, wallet JSON |
| GET | `/wallets/{id}/transfers?page=0&size=20` | `200 OK`, paginated incoming and outgoing transfers |
| GET | `/transfers` | `200 OK`, array of transfer DTOs |
| POST | `/transfers` | `201 Created`, transfer JSON and `Location: /transfers/{id}` |
| GET | `/transfers/{id}` | `200 OK`, transfer JSON |

Create a wallet with a server-generated UUID and a fictitious initial balance:

```bash
curl -i http://localhost:8080/wallets \
  -H 'Content-Type: application/json' \
  -d '{"balance":100.00}'
```

The `balance` field is required, must be non-negative, and supports at most
17 integer digits and two decimal places. Invalid balances return `400` with
ProblemDetail and `errors.balance`. Zero is allowed. The POST endpoint always
creates a new UUID, rather than accepting an existing wallet ID for an update.
The existing `GET /wallets/{id}` returns `404` for a missing wallet.

Retrieve a transfer using the UUID returned by `POST /transfers`:

```bash
curl -i http://localhost:8080/transfers/UUID_FROM_POST_RESPONSE
```

The transfer response contains `id`, `sourceWalletId`, `targetWalletId`, `amount`,
`status`, and `createdAt`. A missing transfer returns `404` with ProblemDetail;
a malformed UUID returns `400`. Wallet associations are fetched for transfer
lookup so response mapping works with Open EntityManager in View disabled.
List wallets or transfers:

```bash
curl -i http://localhost:8080/wallets
curl -i http://localhost:8080/transfers
```

Collection responses are JSON arrays of the same DTOs used by individual GETs;
empty collections return `[]` with `200`. Both listings currently return all
records without pagination or a guaranteed order. Transfer listing fetches the
source and target wallets using EntityGraph so mapping works after the repository
session closes. Wallet history has a separate paginated endpoint described below.

## Paginated wallet history

```bash
curl -i 'http://localhost:8080/wallets/WALLET_UUID/transfers?page=0&size=20'
```

The response is a stable API DTO, rather than Spring's internal Page serialization:

```json
{
  "content": [],
  "page": 0,
  "size": 20,
  "totalElements": 0,
  "totalPages": 0,
  "hasNext": false
}
```

Each content item uses TransferResponse: id, sourceWalletId, targetWalletId,
amount, status and createdAt. The history includes transfers where the requested
wallet is either source or target, newest first by createdAt DESC and id DESC.
The ID provides a unique tie-break for equal timestamps. Unrelated transfers are
excluded from both content and totals.

Spring Data PageRequest, Pageable and Page perform database pagination and metadata
calculation. The repository uses JPQL with an explicit matching countQuery and an
EntityGraph for both ManyToOne wallets, so DTO mapping works with open-in-view off.
The service performs an ordinary wallet lookup and runs in a read-only transaction;
reading history does not acquire the pessimistic wallet locks used by transfers.
The repository contract intentionally uses Spring Data pagination types for this
Spring/JPA project, avoiding a second pagination abstraction.

- page defaults to 0 (zero-based); size defaults to 20.
- page must be non-negative, and size must be between 1 and 100.
- Offsets larger than Integer.MAX_VALUE are rejected because JPA pagination uses
  an integer offset. Invalid values or non-numeric parameters return 400 ProblemDetail.
- A malformed wallet UUID returns 400; a missing wallet returns 404 ProblemDetail.
- An existing wallet without history returns 200 with empty content and zero totals.
- A page beyond the last returns 200 with empty content, preserving filtered totals.
- Ordering is fixed; no client-selectable sorting is exposed. No Idempotency-Key is needed.

Offset pagination does not preserve a snapshot across HTTP requests. New transfers
can shift records between pages, and READ COMMITTED does not guarantee that content
and count observe the same snapshot under concurrent writes. Cursor pagination or
stronger snapshot requirements are future work if the product needs those guarantees.
The source/date/id and target/date/id indexes already exist; no migration is needed.

Tests cover both directions, unrelated data, equal timestamps, page boundaries,
filtered totals, default parameters, limits and ProblemDetail errors. Bruno adds
source/target history, an empty page beyond the end, invalid pagination and a
missing wallet, all using the IDs captured by the collection's existing creation flow.

## Business rules

1. The amount must be positive and have no more than two decimal places.
2. Source and target wallets must exist and be different.
3. The source wallet must have sufficient balance.
4. An invalid request must not change any balance.
5. Debiting the source, crediting the target, recording the transfer, and completing its idempotency reservation happen in one database transaction.

## Transfer idempotency

`POST /transfers` requires `Idempotency-Key`, generated and preserved by the caller
before its first attempt. It identifies one intended transfer; reuse it with the
same payload after a timeout or lost response. A new intended transfer needs a new
key. The API accepts 1–128 visible ASCII characters without spaces, is case
sensitive, and recommends UUIDs. Missing or invalid keys return `400` ProblemDetail.

```bash
curl -i http://localhost:8080/transfers \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-transfer-001' \
  -d '{"sourceWalletId":"11111111-1111-1111-1111-111111111111","targetWalletId":"22222222-2222-2222-2222-222222222222","amount":25.50}'
```

Repeat this request to get `201`, the same transfer ID, body and `Location`, without
another debit or credit. Source, target and amount identify the payload; JSON field
order is irrelevant and `25.5` equals `25.50`. Amounts with more than two decimal
places are rejected, never rounded. Reusing a completed key with different valid
transfer data returns `409` with `code: IDEMPOTENCY_KEY_REUSED`.

Keys have global scope within `POST /transfers` for this unauthenticated demo and
are retained without automatic expiry. Introducing authentication will require
scoping keys to the authenticated caller and authorizing access before replay.
The client must persist its key across retries and restarts.

### Transaction and concurrency decisions

`transfer_idempotency` is managed through explicit SQL and Liquibase. Migration
003 creates its key as VARCHAR(128), with the corresponding format check. Its
primary key arbitrates simultaneous attempts using `INSERT ... ON CONFLICT DO NOTHING`.
Under explicit READ COMMITTED isolation, an unsuccessful insert is followed by a
separate SELECT to read the committed winner. Checking for a key before insertion
would not by itself prevent a race.

Reservation, wallet locks, debit, credit, transfer insert and reservation completion
share one Spring transaction and EntityManager. There is no independently committed
PROCESSING reservation. Failure rolls everything back, freeing the key; business
and infrastructure errors are not cached. A later retry can therefore succeed if
conditions change, and a rolled-back key is not bound to its earlier payload.
The native completion update flushes the JPA insert first to satisfy its foreign key.

A second caller waits for the key's owner. After commit it replays or reports a
payload conflict; after rollback it can acquire the reservation and execute. The
reservation wait is limited by `jwallet.idempotency.lock-timeout-ms` (default 2000).
A PostgreSQL lock timeout during reservation rolls back the attempt and returns
`409` with `code: IDEMPOTENCY_REQUEST_IN_PROGRESS`. Retry later using the same key
and payload. Only this reservation timeout is mapped to that code; other database
failures are not disguised as idempotency conflicts. Previous lock_timeout settings
are restored after successful reservation and transaction-local settings disappear
on rollback. The timeout is not an overall request deadline.

Successful replays happen before any new balance checks. Different keys still
compete for balances: both wallets are acquired with PESSIMISTIC_WRITE, sequentially
in Java UUID natural order, before checking funds. All transfer calls follow that
order. This protects both debits and credits across application instances sharing
the same PostgreSQL database.

### Verification

Unit tests cover replay, equivalent decimal representations, changed source/target/
amount, distinct and case-sensitive keys, invalid keys and the 128-character limit.
PostgreSQL integration tests cover committed replay in a fresh transaction,
rollback after actual SQL flush and retry with the same key, business rejection,
four simultaneous requests for one key, two keys competing for insufficient funds,
and a held reservation timing out followed by successful retry after owner rollback.
HTTP tests cover the required header, identical response and Location on replay,
and `409` ProblemDetail for changed payload. Tests create random wallets and clean
only their own reservations, transfers and wallets. Integration uses temporary PostgreSQL 17.11 containers managed by Spring Boot.
The local Compose database and its credentials are not used by tests.

## Architecture decisions

The API is a single Spring Boot application organized by wallet, transfer and shared
packages. Controllers handle HTTP and DTOs; services coordinate rules and transactions;
repository adapters implement database access. JPA annotations and Spring Data page
types are intentional dependencies in this small learning project. A separate domain
pagination model would add conversion code without a current requirement.
Transaction, idempotency, lock ordering and history pagination decisions are documented
in their respective sections above.

## Roadmap

### Day 2 — Persistence and consistency

- Persist wallets and transfers in PostgreSQL with JPA and Liquibase migrations.
- Make balance updates transactional.
- Idempotency, ordered wallet locking and paginated wallet history implemented.

### Day 3 — Delivery quality

- HTTP and PostgreSQL integration tests run with Testcontainers.
- Docker Compose runs the API and PostgreSQL with health checks.
- GitHub Actions workflow is implemented; its first successful remote run still needs verification.
- Complete usage documentation and architectural decisions.

### Day 4 — Optional improvements

- Add operational visibility with Actuator and structured logs.
- Explore a small asynchronous notification extension only if the core is complete.

## Running locally

Start Docker Desktop. On a fresh clone, prepare the local environment file:

```bash
cp .env.example .env
```

Set `DB_PASSWORD` in `.env` to a local password. The file is ignored by Git;
`.env.example` documents the required variables. Keep the file in simple
`KEY=value` format, without `export` or shell expressions.

From the project root, build and start the API and PostgreSQL together:

```bash
docker compose up --build -d --wait
```

The API listens at http://localhost:8080. Compose waits for PostgreSQL's health
check before starting the API; Liquibase then applies migrations during application
startup. Allow application startup to finish before sending requests. The image
build uses Maven and JDK 21 and runs on JRE 21, so Java and Maven are not required
on the host for this mode. Image packaging skips tests; run the full test suite
separately as described below.

Compose reads `.env` for variable substitution and passes only the database URL,
username and password to the API. The JDBC URL uses `postgres:5432` inside the
Docker network regardless of the database's published host port. `.env` is excluded
from the build context and is not copied into the image. The default profile does
not seed demo wallets; create wallets through POST /wallets.

```bash
docker compose logs -f api
docker compose stop
```

Stopping services preserves the database volume. Open http://localhost:8080/actuator/health in your browser. A healthy application
returns HTTP 200 with `"status":"UP"` in its JSON response (health group names
may also be included). The status includes PostgreSQL connectivity;
unhealthy dependencies can produce HTTP 503. Health details are not exposed.
Compose checks this endpoint every 10 seconds, with a 30-second startup grace
period and three consecutive failures before marking the API unhealthy.
`docker compose ps` shows the API and database health status.

Alternatively, with Java 21 installed, start PostgreSQL in Docker and run the
application on the host with the demo profile:

```bash
docker compose up -d --wait postgres
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
```

The database name, username, password, and host port come from `.env`.
Docker Compose loads this file automatically; Spring imports it explicitly as
a properties file. In the IDE, use the project root as the working directory.
The default host is `localhost` and the default port is `5432`.
Environment variables can override the file; `DB_URL` can override the complete
application JDBC URL.

PostgreSQL 17 stores its data in a named volume mounted at `/var/lib/postgresql/data`.
The exposed port is bound to loopback. Initialization variables affect only an
empty data volume; changing `.env` does not change existing database credentials.

Check health, connect to the database, or stop it while preserving its data:

```bash
docker compose ps
docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
docker compose stop postgres
```

Inside `psql`, use `\conninfo` to inspect the connection, `\dt` to list tables,
and `\q` to exit.

Liquibase applies versioned changelogs before Hibernate validates the schema
(`ddl-auto=validate`). The database contains `wallets`, `transfers`, `transfer_idempotency`, and Liquibase's
`databasechangelog` and `databasechangeloglock` tracking tables.
Services use JPA repositories. The `demo` profile creates sample wallets only
when their identifiers are absent, preserving existing balances. Transfer
creation timestamps are generated by Hibernate on persistence.

## Generating migrations from entities

Flyway was replaced with Liquibase so generation works through Maven without
an IntelliJ Ultimate subscription. The `db-migrations` Maven profile loads the
local `.env` in the `initialize` phase and exposes the Hibernate extension only
to the build plugin, not to the running application.

1. Start PostgreSQL and ensure existing migrations have been applied.
2. Change the JPA entities.
3. Generate a new candidate changelog using a new output filename:

```bash
./mvnw -Pdb-migrations compile liquibase:diff \
  -Dmigration.output=target/003-describe-your-change.xml
```

`compile` runs `initialize`, loads `.env`, and compiles the latest entities.
The diff compares these entities (desired schema) with the database (current
schema). Generation does not apply changes. No output file is created when
there are no differences. Reusing an existing output file appends changesets;
use a fresh filename for each generation attempt.

4. Review the candidate, including types, nullability, relationships, indexes,
   and any destructive operations. Check constraints are not generated by the
   configured Hibernate diff extension: the initial four checks are maintained
   explicitly in `002-business-checks.sql`. Review and write corresponding SQL
   changesets when those entity constraints change. Renames and data migrations
   also need explicit review.
The `transfer_idempotency` table is intentionally SQL-managed and has no JPA entity.
Hibernate diff generation may suggest dropping it or its constraints: preserve it
when reviewing candidates. Changes to this table require explicit SQL migrations.

5. Move the reviewed file into `src/main/resources/db/changelog` and add an
   ordered include in `db.changelog-master.xml`, for example:

```xml
<include file="003-describe-your-change.xml"
         relativeToChangelogFile="true"
         logicalFilePath="db/changelog/003-describe-your-change.xml"/>
```

The stable logical path ensures Maven and Spring identify the same changesets.
The initial generated schema is `001-initial-schema.xml`; do not modify
already-executed changesets. Add new changesets for later schema changes.

6. Preview pending SQL, then start the application or execute the tests:

```bash
./mvnw -Pdb-migrations initialize liquibase:updateSQL
./mvnw test
```

The SQL preview is written to `target/liquibase/migrate.sql` and does not apply
migrations. Application startup and the Spring context test apply pending
migrations using the master changelog, then Hibernate validates table mappings.
The Maven connection uses `DB_PORT`, `DB_NAME`, `DB_USER`, and `DB_PASSWORD` from
`.env`; `DB_URL` overrides are currently supported only by Spring.

## Testing

Use JDK 21 and start Docker Desktop (or another Testcontainers-compatible Docker
runtime), then run:

```bash
./mvnw -version
./mvnw clean verify
```

Maven must report Java 21. Set JAVA_HOME to your JDK 21 installation if needed.
No Compose services, `.env` file, DB_* credentials or manually created database
are required for tests. The first run downloads the test dependencies and Docker
images, so it needs network access.

`PostgresIntegrationTest` imports a shared test configuration and disables the
application's `.env` import. `PostgresTestConfiguration` declares a PostgreSQL
17.11 container with a test-only database and credentials. `@ServiceConnection`
supplies JDBC and Liquibase connection details, taking precedence over application
connection properties. Docker assigns a free host port; no volume or fixed port
from Compose is used. Spring starts a container per cached application context
and stops it when that context closes. Contexts with the same configuration may
share a container. Container reuse between Maven executions is not enabled.

Liquibase applies the real migrations to each new test database and Hibernate
validates the schema. The context test checks that the datasource points to the
container and that all eight changesets were applied. Persistence and HTTP tests
exercise commits, rollback after a SQL flush, idempotency, concurrency and history
pagination against PostgreSQL. They retain cleanup of their own fixtures so tests
sharing a context do not depend on execution order.

The integration classes keep their `*Test` names and run through Maven Surefire
alongside unit tests, so both `./mvnw test` and `./mvnw verify` include them. Docker
must be available: integration failures are not silently skipped.

To execute only the current unit tests, without Docker:

```bash
./mvnw -Dtest=WalletServiceTest,TransferServiceTest,TransferHistoryServiceTest test
```

## Continuous integration

The workflow in `.github/workflows/ci.yml` is named **Java CI**, with a stable
**Build and test** job/check name. It uses an Ubuntu 24.04 GitHub-hosted runner,
Temurin Java 21 and the Maven Wrapper configured in this repository. Maven
artifacts are cached using the POM and wrapper configuration as the cache key.

The workflow runs on pushes to `main`, `develop`, `feature/**`, `release/**` and
`hotfix/**`, and on pull requests targeting `main` or `develop`. Pull requests
also run again when new commits are pushed. `workflow_dispatch` supports manual
execution once the workflow is present on the default branch. Trigger filters
can be adjusted in the workflow's `on` section.

The build checks Java/Maven and Docker availability, then runs:

```bash
./mvnw --batch-mode --no-transfer-progress clean verify
```

This compiles the code, runs both unit and PostgreSQL integration tests, and
packages an executable Spring Boot JAR. Testcontainers uses Docker on the runner;
no Compose services, `.env`, repository database secrets or external database are
needed. A failing test fails the job. The workflow does not skip integration
tests and does not set `continue-on-error` for verification.

Surefire reports are retained as the `test-reports` artifact for seven days,
including after a failed build when reports exist. A successful job also uploads
the executable JAR as `jwallet-jar` for seven days. The workflow has read-only
repository permissions, a 20-minute job timeout, and cancels obsolete executions
for the same event and ref when a newer run starts. It does not deploy the API.

### Enabling and reviewing CI on GitHub

1. Commit and push the feature branch, then open a pull request into `develop`.
2. Ensure repository Settings > Actions > General permits GitHub Actions and
   the official `actions/checkout`, `actions/setup-java` and `actions/upload-artifact`
   actions used by the workflow.
3. Open Actions > Java CI (or the pull request checks) and verify the first remote
   execution, test count, build outcome and downloadable artifacts.
4. After the check has run, select **Build and test** as a required check in the
   branch rules for `develop` and `main` if merges must require passing CI.
5. Integrate the workflow into `main` before expecting the manual **Run workflow**
   button on the default branch. Automatic push/PR triggers are already in YAML;
   no second Maven workflow needs to be created through the GitHub template.

Local validation does not establish that a GitHub Actions execution passed.
Record the first successful remote run in the project roadmap after reviewing it.
