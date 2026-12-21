# Smart news backend

This is the backend for the Smart news which is responsible of downloading news from different sources as provide an API for the frontend to use.

## How to run

First start the postgres database with the docker-compose.yml inside ops:

```
cd ops
docker-compose up -d
```

Then run the application with Maven:

```
mvn spring-boot:run
```

## Stack

- Java 21
- Spring Boot 3.4.4

## Database access

SmartNews uses Spring JDBC/JPA for database access. Before deploying V012,
check that the configured JDBC role owns the SmartNews tables, the Flyway
history table and the contributions ID sequence. Flyway and the application
use the same credentials. A separate runtime role would need its own grants
and RLS policies.

V011 and V012 enable row-level security without adding client policies.
The `afterMigrate.sql` callback enables RLS on the Flyway history table
after Flyway releases its migration lock.
V012 revokes direct table and sequence privileges from PUBLIC and from
the Supabase roles `anon` and `authenticated` when present. Review any
existing custom policies and inherited permissions separately. For new
tables, enable RLS and review grants in the migration that creates them.

In Supabase, review automatic grants for new tables and disable the Data API
if no other application in the project needs it. These project-wide settings
are managed outside Flyway.

## Recommendation processing

Run `mvn clean verify` with Docker running. The integration suite starts an isolated
PostgreSQL 18 instance with pgvector, applies Flyway migrations and uses simulated
AI responses. Without Docker, Testcontainers skips these tests.

The first authenticated request creates a user if necessary. Votes and snapshot
replacement lock the same user row. Embedding and chat work runs after commit.
The scheduled indexer retries missing votes every five minutes.

`GET /api/recommendations` returns the full list with `generatedAt` and `pending`.
While pending, pass the original timestamp unchanged to
`GET /api/recommendations/reasons?generatedAt=...`. The response maps article IDs
to reasons. A replaced snapshot returns an empty map with `pending=false`.

| Variable | Default | Effect |
| --- | --- | --- |
| EMBEDDING_RETENTION_DAYS | 30 | Daily cleanup at 03:15 UTC keeps all voted articles and at least the indexing window (recommendation window plus 24 hours). |
| OPENAI_MAX_ATTEMPTS | 2 | Includes the initial request. |
| HTTP_CONNECT_TIMEOUT | 3s | Spring HTTP client connection timeout. |
| HTTP_READ_TIMEOUT | 20s | Spring HTTP client read timeout per attempt. |

## Recommendation analytics

The account menu links authorized users to `/admin/analytics`. Configure the backend
with `ANALYTICS_ADMIN_EMAILS` (comma-separated Google account emails), a private
`JWT_SECRET` of at least 32 random bytes, and `FRONTEND_URL` matching the browser
origin. Changing the signing secret invalidates existing sessions. Access is closed
if the list is empty or the repository's default signing key is in use.
In local YAML the corresponding properties are `app.analytics.admins`, `jwt.secret`
and `app.frontendURL`. Keep actual values in the ignored file only.

Flyway V010 and V011 create and protect JDBC analytics tables. The backend must
use the owning database role, as in the default Flyway configuration. The report
returns aggregated data without email addresses. Visit records reference the
authenticated account and store the delivered article IDs in order. Interactions
are unique per visit, article and event type. A repeat vote updates the rating.
The client batches interaction events and counts visible cards after one second at
50% visibility. A click opens the detail page. CTR uses only clicks with an
impression. Events are attributed to the UTC delivery period, including votes
after leaving the list. The recommendation algorithm label describes the order
served on entry, before any subsequent explanations arrive.

Reports aggregate on demand over up to 90 days. The dashboard refreshes every
minute. Cleanup runs at 03:30 UTC, retaining `ANALYTICS_RETENTION_DAYS` days
(default 90). Comparisons with earlier periods may have incomplete coverage.
Spring Boot Actuator collects Micrometer timers without publishing web endpoints.

AI costs are estimates in USD for standard input/output tokens, without discounts,
taxes, or special pricing tiers. No prompts or model responses are saved in usage
records. Insert a new row in `ai_model_pricing` for each price change, with
`model`, `effective_from` and the input/output rates per million tokens.
Unknown prices or missing usage are excluded from totals and counted separately.
Costs per reader and generated list divide all measured AI spend in the period
by the corresponding count. Monthly projections use the current UTC month.
