# fintrace-core

The heart of fintrace, a personal finance ledger. Core owns the domain, the database and every
calculation: workspaces, accounts, categories, operations, transfers, balances, statistics and currency
conversion. The other services and clients only talk to its REST API.

Kotlin, Spring Boot 4, Java 25, PostgreSQL 18.

## Try it

You need JDK 25 and Docker. In your IDE, run `main` in
`src/test/kotlin/com/github/melancholic/fintrace/core/TestFintraceCoreApplication.kt`. It starts Core with
its own PostgreSQL in a container.

- Swagger UI: <http://localhost:8080/swagger-ui.html>
- Health: <http://localhost:8080/actuator/health>

Without an identity provider, those pages work but every API call answers 401. To make real calls, set
`FINTRACE_OAUTH2_ISSUER_URI` to an OpenID Connect issuer (fintrace uses Keycloak). Its tokens need
`fintrace-core` in `aud` and the realm role `fintrace:user`; `/admin/**` needs `fintrace:admin`.

Started this way, Core uses fixed test exchange rates, and its database is gone when it stops.
`./gradlew bootRun` does not work, as it has no database.

## Build and test

```bash
./gradlew clean test                              # unit and integration tests; needs Docker
./gradlew test --tests '*SchemaMigrationTest'     # one class
./gradlew build                                   # tests, the jar, and openapi.json
```

Local builds format the code with ktlint. CI only checks it.

**After an API change, run `./gradlew build` and commit `openapi.json`.** It is the contract the other
services generate their types from, and CI fails if it is out of date.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | none | The PostgreSQL database |
| `FINTRACE_OAUTH2_ISSUER_URI` | none, required | The issuer whose tokens are accepted |
| `CURRENCY_RATES_BASE_URL` | `https://api.frankfurter.dev` | A [Frankfurter](https://frankfurter.dev) API for exchange rates |
| `CURRENCY_RATES_WARM_UP` | `false` | Load the rates' history at startup |
| `FINTRACE_LEGACY_ZONE` | empty | Only for upgrading a database from before v0.1.0: the time zone its times were written in |
| `LOG_LEVEL` | `INFO` | fintrace's own log level |

Flyway migrates the database at startup.

## How it works

**Events are the source of truth.** Every change inside a workspace is a command. Its handler validates it,
appends an event to `t_events`, then updates the ordinary tables (`t_accounts`, `t_operations` and so on)
in the same transaction. Those tables are projections: they can be rebuilt from the events, so nothing else
may write to them. Workspaces and users are the exception, and are stored directly.

A few rules explain most of the code:

- **Balances are never stored.** A balance is the nearest earlier *anchor*, a balance the user actually
  observed, plus the operations after it.
- **A transfer is two linked entries**, created, changed and cancelled together. Statistics leave transfers out.
- **Amounts are signed in the database and absolute in the API**, where `kind` says which way the money went.
- **Someone else's workspace is a 404**, not a 403.
- **Deleting is mostly soft**: accounts are archived, operations cancelled, categories hidden.
- **History can only be imported into a new workspace**, in a single transaction.

### Finding your way around

Under `src/main/kotlin/com/github/melancholic/fintrace/core/`:

| Package | What is there |
| --- | --- |
| `api/v1` | Controllers, DTOs and mappers |
| `facade` | Transaction boundaries and the caller's identity |
| `service` | Domain rules; `service/command/handler` has the command handlers |
| `domain` | Commands, events, entities and projections |
| `dao` | SQL |
| `security` | Resolving who is calling |
| `integration` | The exchange rate client |
| `jobs` | Scheduled clean-up |

Migrations are in `src/main/resources/db/migration`, with the SQL functions behind balances, feeds and
statistics in its `repeatable` directory.

## Docker and releases

The Dockerfile copies a jar that is already built, so build it first:

```bash
./gradlew bootJar && docker build -t fintrace-core .
```

Pushing a `vX.Y.Z` tag publishes `ghcr.io/fintrace-project/fintrace-core` and a GitHub release with
`openapi.json` attached.

## Related repositories

- [`fintrace-bff`](https://github.com/fintrace-project/fintrace-bff): sign-in and the public edge
- [`fintrace-web`](https://github.com/fintrace-project/fintrace-web): the web UI
- [`fintrace-mok-importer`](https://github.com/fintrace-project/fintrace-mok-importer): imports from the MOK app
- [`fintrace-tests`](https://github.com/fintrace-project/fintrace-tests): tests against the whole stack

## Licence

No licence has been chosen yet, so all rights are reserved.
