# Dan's Portfolio Website

A Kotlin web application built with Ktor and Spring Security, now with a React SPA frontend for landing/login/profile flows.

## Tech Stack

- **Framework**: Ktor 2.1.2
- **Security**: Spring Security 5.7.3
- **Frontend**: React 18 + React Router 6 + Vite 4
- **Database**: PostgreSQL (production) / H2 (development)
- **Build System**: Gradle with Kotlin DSL
- **ORM**: Kotliquery
- **Migrations**: Flyway
- **Functional Programming**: Arrow
- **Password Hashing**: BCrypt

## Features

- React single-page frontend with `/`, `/login`, `/profile`, signup, and password-reset flows
- JSON auth API endpoints for SPA login/session handling
- Email-verified accounts with single-use, one-hour password reset links and session revocation
- Legacy server-rendered login flow preserved at `/legacy-login`
- Encrypted cookie sessions
- Database migrations with Flyway
- Type-safe SQL queries with Kotliquery
- Functional error handling with Arrow Either
- HTML templating with kotlinx.html
- RESTful JSON endpoints
- Single Page Application support

## Requirements

- JDK 17 or later
- Gradle
- Node.js 16+ and npm (for frontend development/build)

## Getting Started

### Running Locally

```bash
./gradlew run
```

The application runs on port 4207 by default.

### Frontend Development (Hot Reload)

Run backend and frontend dev servers in separate terminals:

```bash
# Terminal 1
./gradlew run

# Terminal 2
cd frontend
npm install
npm run dev
```

Then open `http://localhost:5173`.

Vite proxies `/api/*` to the Ktor backend at `http://localhost:4207`.

### Environment Configuration

Set the `KOTLINBOOK_ENV` environment variable:

| Value | Description |
|-------|-------------|
| `local` (default) | Development with H2 in-memory database |
| `production` | Production with PostgreSQL |

The `production` setting reads its values from environment variables (see
`src/main/resources/app-production.conf`).

#### Environment File

An example environment file is provided at [`.env.example`](.env.example). Copy
it and fill in your own values:

```bash
cp .env.example .env
```

`.env` is git-ignored, so your secrets are never committed. The example file is
safe to commit because it only contains placeholders.

| Variable | Required | Description |
|----------|:--------:|-------------|
| `KOTLINBOOK_ENV` | Yes | Set to `production` to load `app-production.conf`. Defaults to `local`. |
| `KOTLINBOOK_HTTP_PORT` | Yes | Port the HTTP server listens on (default `4207`). |
| `KOTLINBOOK_DB_URL` | Yes | JDBC URL, e.g. `jdbc:postgresql://localhost:5432/portfolio_website`. |
| `KOTLINBOOK_DB_USER` | Yes | PostgreSQL username. |
| `KOTLINBOOK_DB_PASSWORD` | Yes | PostgreSQL password. |
| `KOTLINBOOK_COOKIE_ENCRYPTION_KEY` | Yes | Hex-encoded session cookie encryption key (16 bytes). |
| `KOTLINBOOK_COOKIE_SIGNING_KEY` | Yes | Hex-encoded session cookie signing key (32 bytes). |
| `KOTLINBOOK_REMEMBER_ME_KEY` | Yes | Hex-encoded remember-me key. |
| `KOTLINBOOK_KITCHEN_WHITELIST` | Yes | Comma-separated email addresses allowed to use the Kitchen section. |
| `KOTLINBOOK_PUBLIC_BASE_URL` | Yes | Public origin of the deployed site (scheme + host, no trailing slash), e.g. `https://www.example.com`. Used to build the verification links in account emails. |
| `KOTLINBOOK_EMAIL_FROM` | Yes | From-address for account emails, e.g. `no-reply@example.com`. |
| `KOTLINBOOK_SMTP_HOST` | Yes | SMTP server hostname used for account email delivery in production. |
| `KOTLINBOOK_SMTP_PORT` | Yes | SMTP port, e.g. `587`. |
| `KOTLINBOOK_SMTP_USERNAME` | Yes | SMTP username. The variable must be present in the environment, but its value may be empty for unauthenticated relays. |
| `KOTLINBOOK_SMTP_PASSWORD` | Yes | SMTP password; must be non-empty whenever `KOTLINBOOK_SMTP_USERNAME` is non-empty (may be empty otherwise). |
| `KOTLINBOOK_SMTP_STARTTLS` | Yes | `true` or `false`; when `true`, STARTTLS is required for the SMTP connection. |

`KOTLINBOOK_KITCHEN_WHITELIST` is required: production startup fails when it is
unset. It is a comma-separated list of email addresses; each entry is trimmed of
surrounding whitespace and case-folded, so `  Chef@Example.com ` matches
`chef@example.com`. An empty value denies everyone, including the site owner.
The whitelist is read only at startup, so changing it requires a restart or
redeployment.

Generate secure random values for the secrets with:

```bash
openssl rand -hex 16   # KOTLINBOOK_COOKIE_ENCRYPTION_KEY
openssl rand -hex 32   # KOTLINBOOK_COOKIE_SIGNING_KEY
openssl rand -hex 32   # KOTLINBOOK_REMEMBER_ME_KEY
```

#### Build-Time Frontend Values (VITE_PRIVACY_*)

The three `VITE_PRIVACY_*` values are **build-time only**, unlike the runtime
variables above. They are baked into the JavaScript bundle when the frontend is
built, so they must be set before `npm run build` / `./gradlew shadowJar`:

```bash
cd frontend && npm run build     # frontend bundle
./gradlew shadowJar              # production JAR (builds the frontend too)
```

The Docker image only carries the already-built bundle — the Dockerfile copies
the prebuilt JAR and does not build the frontend. Supplying them only to
`docker run` cannot change an already-built bundle — a rebuild is required.
Never put real secrets in `VITE_` values: everything in a `VITE_` variable is
readable by every visitor.

| Variable | Required | Description |
|----------|:--------:|-------------|
| `VITE_PRIVACY_CONTACT_EMAIL` | Yes (for launch) | Privacy/deletion contact shown on `/privacy` and `/terms`. |
| `VITE_PRIVACY_HOSTING_PROVIDER` | Yes (for launch) | Hosting provider display name disclosed on `/privacy`. |
| `VITE_PRIVACY_EMAIL_PROVIDER` | Yes (for launch) | Email (SMTP) provider display name disclosed on `/privacy`. |

These values are displayed as operator-supplied legal details and are never
fabricated. An empty value renders a visible `Not configured` placeholder on
the legal pages; `Not configured` is a launch blocker, not acceptable public
copy. Public launch also requires operator approval of the final legal wording
on `/privacy` and `/terms` — the baseline copy in this repository is not
jurisdiction-specific certification or legal advice.

#### Account Email Delivery

Account emails (verification links, password reset links, and account notices)
are delivered by `EmailSender` with two modes (`emailDelivery` in `app*.conf`):

- **Local development** (`KOTLINBOOK_ENV=local`): the default `log` mode uses
  `LogEmailSender`, which prints each account email — subject, body, and the
  verification or reset link — to the server log. Workflow: sign up with a
  unique test email, read the verification link out of the log output of
  `./gradlew run`, open it (or `POST /api/verify-email` with its token), then
  sign in. To test password recovery locally, request a reset for the verified
  address and read the `Reset your password` message from the same log; open
  its `/reset-password#token=<64 hex>` link (or `POST /api/reset-password` with
  the token) and choose a new password. Never use the log sender in production:
  it does not deliver mail.
- **Production** (`KOTLINBOOK_ENV=production`): `smtp` mode sends through the
  configured SMTP server and **fails fast at startup** when the SMTP/public
  base URL configuration (`KOTLINBOOK_PUBLIC_BASE_URL`, `KOTLINBOOK_EMAIL_FROM`,
  `KOTLINBOOK_SMTP_*`) is missing or invalid. Every `KOTLINBOOK_SMTP_*`
  variable must be present in the environment: `KOTLINBOOK_SMTP_USERNAME` may
  be empty for unauthenticated relays (and its password may then be empty too),
  but a non-empty username with a blank `KOTLINBOOK_SMTP_PASSWORD` is rejected
  at startup.

Delivery is synchronous after the database commit without a queue or outbox.
Delivery failures are recoverable through the resend endpoint and produce the
same generic public response as success. A durable email queue is a future
reliability improvement, not part of this release. Verification links are valid
for 24 hours, and resends are rate-limited by a 60-second per-account cooldown
plus the edge limits below.

#### Password Reset

`POST /api/forgot-password` with `{ "email": "..." }` returns the same HTTP 202
generic response whether the address is unknown, unverified, or verified. For a
verified account it sends a `Reset your password` email containing a
`/reset-password#token=<64 hex>` link; an unverified account receives the
existing verification instructions instead, and an unknown address receives no
email.

Reset tokens are stored only as SHA-256 hashes, expire after **1 hour**, and are
**single-use**. A successful reset deletes all reset tokens for the account,
updates the BCrypt password hash, and increments the account's session version
so every existing account session is rejected; it does not automatically sign
the user in. Reset emails are rate-limited by a separate 60-second per-account
cooldown (in addition to the edge limits below). Expired reset tokens are
cleaned up during later reset requests or reset attempts.

The file can be passed to Docker and the helper scripts:

```bash
./create_db.sh .env          # create the PostgreSQL user/database (see Database Setup)
./run_docker.sh .env         # run the container
```

### Database Setup

The PostgreSQL user and database are created by [`create_db.sh`](create_db.sh).
It reads `KOTLINBOOK_DB_URL`, `KOTLINBOOK_DB_USER`, and `KOTLINBOOK_DB_PASSWORD`
from the environment file and performs four steps:

1. Brings up PostgreSQL (Docker mode only) and waits until it accepts connections
2. Creates the user from `KOTLINBOOK_DB_USER`
3. Creates the database named in `KOTLINBOOK_DB_URL` (e.g. `portfolio_website`)
4. Grants the user full privileges on that database and its `public` schema

Two modes are available:

```bash
./create_db.sh --docker .env    # start PostgreSQL in a Docker container (default)
./create_db.sh --service .env   # use an already running PostgreSQL service
```

The flag can be omitted (`./create_db.sh .env` runs in Docker mode). Run the
script with `--help` to see its usage message.

#### Docker Mode (default)

Starts a container named `postgres` from the `postgres:latest` image, exposing
port `5432` with the superuser `postgres` / `password`. Data is stored in the
`kotlinbook_pgdata` Docker volume, so it survives container restarts. Any
existing container with that name is removed and replaced (the volume is kept).
Requires `docker` on PATH.

#### Service Mode

Connects to an already running PostgreSQL service instead of starting a
container. Requires `psql` on PATH (the script errors out if it is missing).
The host and port are taken from `KOTLINBOOK_DB_URL`, defaulting to
`localhost:5432`.

Before using this mode, set a password on the admin superuser — a freshly
installed PostgreSQL service has none. Run this once after bringing the
service up:

```bash
sudo -u postgres psql -c "ALTER USER postgres WITH PASSWORD 'password';"
```

Replace `'password'` with your admin password, if you set one. The script
authenticates with these (optional) variables, overridable in the environment
file or the shell:

| Variable | Default | Description |
|----------|---------|-------------|
| `KOTLINBOOK_DB_ADMIN_USER` | `postgres` | Admin user used to create the app user and database |
| `KOTLINBOOK_DB_ADMIN_PASSWORD` | `password` | Admin user's password |

#### Re-running the Script

`CREATE USER` and `CREATE DATABASE` fail if the user or database already
exists, so the script is intended for first-time setup. To start over, drop
the user and database (or, in Docker mode, delete the container and the
`kotlinbook_pgdata` volume with `docker volume rm kotlinbook_pgdata`) and run
the script again. Flyway migrations are applied automatically when the
application starts.

### Building

Build the production JAR:

```bash
./gradlew shadowJar
```

`processResources` depends on `buildFrontend`, so Gradle automatically:
1. Runs `npm install` in `frontend/`
2. Runs `npm run build`
3. Copies `frontend/dist/*` to `src/main/resources/public/`

Build a Docker image:

```bash
docker build -f Dockerfile -t kotlinbook:latest .
```

### Running with Docker

Run the container:

```bash
docker run --network host -d --name kotlinbook kotlinbook:latest
```

If you need to pass environment variables (e.g., for production database), use an environment file. Start by copying the example file and filling it in (see [Environment File](#environment-file)):

```bash
cp .env.example .env
docker run --network host -d --env-file .env --name kotlinbook kotlinbook:latest
```

The container uses the host's network namespace (`--network host`), so the app
listens directly on the host's port 4207 (`KOTLINBOOK_HTTP_PORT`) with no
published ports required. This also means `localhost` in `KOTLINBOOK_DB_URL`
works as-is: the container reaches the host's PostgreSQL over loopback.

Alternatively, you can use the provided helper script:

```bash
./run_docker.sh .env
```

## Operations

### Account Migration (V6) Rollout Checklist

Migration `V6__add_account_verification` normalizes legacy emails (lowercase,
trimmed) and adds email verification. It **fails rather than merging accounts**
if two legacy rows normalize to the same email, so complete this checklist on a
backup and on staging before production rollout:

1. **Pre-V6 normalized-email collision query** — run against the production
   database *before* applying V6. It must return **no rows**:

   ```sql
   SELECT LOWER(TRIM(email)), COUNT(*)
   FROM user_t
   GROUP BY LOWER(TRIM(email))
   HAVING COUNT(*) > 1;
   ```

   If it returns rows, resolve the collisions manually (rename/merge the
   duplicate accounts with the account owners) before migrating.
2. **Take the required database backup**, then apply the migration to a
   staging copy first and exercise signup, verification, and login there.
3. **Confirm legacy accounts are marked verified** — V6 stamps existing rows
   with `email_verified_at = now()`, so immediately after the migration this
   must return `0`:

   ```sql
   SELECT COUNT(*) FROM user_t WHERE email_verified_at IS NULL;
   ```

   (Accounts created after the rollout are `NULL` until they verify by design.)

### HTTPS and Edge Rate Limits

Public deployment **requires HTTPS** at the actual reverse proxy or platform in
front of the app (set `KOTLINBOOK_PUBLIC_BASE_URL` to the `https://` origin).
This repository does not configure a reverse proxy — the operator must enforce
HTTPS and the limits below at the proxy or platform that terminates TLS.

Recommended per-IP edge rate limits (per client IP address):

| Endpoint | Limit |
|----------|-------|
| `POST /api/signup` | 5 requests / 15 minutes / IP |
| `POST /api/resend-verification` | 5 requests / 15 minutes / IP |
| `POST /api/login` | 10 requests / 5 minutes / IP |
| `POST /api/verify-email` | 20 requests / 15 minutes / IP |
| `POST /api/forgot-password` | 5 requests / 15 minutes / IP |
| `POST /api/reset-password` | 20 requests / 15 minutes / IP |

On top of the edge limits, the application enforces a 60-second per-account
cooldown between verification emails and a separate 60-second per-account
cooldown between password-reset emails.

### Manual Account Deletion Runbook

There is no self-service account deletion; the operator performs deletions
manually:

1. **Verify control of the account email.** Send a confirmation request to the
   address on the account and require the requester to respond from that same
   address (or complete a one-time verification link sent to it). Do not delete
   an account based on a request from a different address.
2. **Take the required database backup** and note its retention deadline.
3. **Capture the account's numeric id** before deleting anything:

   ```sql
   SELECT id FROM user_t WHERE email = LOWER(TRIM('user@example.com'));
   ```

   Note the returned value as `<captured id>`; the confirmation checks below
   need it because the user row itself is gone after the deletion.
4. **Delete the normalized user row in a transaction** (emails are stored
   lowercase and trimmed):

   ```sql
   BEGIN;
   DELETE FROM user_t WHERE email = LOWER(TRIM('user@example.com'));
   COMMIT;
   ```

   Related rows clean up automatically: `email_verification_token_t.user_id` and
   `password_reset_token_t.user_id` are `ON DELETE CASCADE` (all verification
   and password-reset tokens for the account are removed), and the Kitchen
   tables' `created_by`/`updated_by` actor references are `ON DELETE SET NULL`
   (shared content is kept with the author reference cleared).
5. **Confirm the deletion** using the id captured in step 3 (query
   `email_verification_token_t` and `password_reset_token_t` directly by
   `user_id`; do not join back to the deleted `user_t` row):

   ```sql
   SELECT COUNT(*) FROM user_t WHERE email = LOWER(TRIM('user@example.com'));
   SELECT COUNT(*) FROM email_verification_token_t WHERE user_id = <captured id>;
   SELECT COUNT(*) FROM password_reset_token_t WHERE user_id = <captured id>;
   ```

   All three must return `0`.
6. **Apply the backup-retention policy.** The backup taken in step 2 (and any
   older backups) still contains the deleted data; retain it only as long as
   the documented backup-retention policy requires, then let it rotate out and
   record the deletion date.

## Testing

Run all tests:

```bash
./gradlew test
```

Run a specific test class:

```bash
./gradlew test --tests "kotlinbook.UserTest"
```

Run tests with verbose output:

```bash
./gradlew test --info
```

## Project Structure

```
frontend/
├── src/
│   ├── components/      # Navbar, ProtectedRoute
│   ├── context/         # AuthContext for session state
│   └── pages/           # LandingPage, LoginPage, ProfilePage
├── package.json
└── vite.config.js

src/
├── main/
│   ├── kotlin/kotlinbook/
│   │   ├── MainSpringSecurity.kt # Primary entry point (mainClass) — starts embedded Jetty, registers BootstrapWebApp
│   │   ├── BootstrapWebApp.kt   # Servlet listener — bootstraps Ktor (as a servlet) and Spring Security
│   │   ├── WebappSecurityConfig.kt # Spring Security filter chain and auth provider
│   │   ├── Main.kt              # Standalone alternative entry point (Ktor/Netty only, no Spring Security)
│   │   ├── MainSpringContext.kt  # Standalone alternative entry point using a Spring ApplicationContext
│   │   ├── Ktor.kt              # Routes and handlers
│   │   ├── Auth.kt              # Authentication logic
│   │   ├── WebappConfig.kt      # Configuration
│   │   ├── db/                  # Database utilities
│   │   ├── domain/              # Domain models
│   │   └── web/                 # HTTP handlers, responses
│   └── resources/
│       ├── app*.conf           # Configuration files
│       ├── db/migration/       # Flyway migrations
│       └── public/             # Static assets
└── test/
    └── kotlin/kotlinbook/
        └── UserTest.kt
```

## Routes

### Main Application (port 4207)

| Method | Path | Auth Required | Description |
|--------|------|:-------------:|-------------|
| GET | `/` | No | SPA entry (React landing page via static `index.html`) |
| GET | `/param_test` | No | Echo the `foo` query parameter |
| GET | `/json_test` | No | Returns a sample JSON response |
| GET | `/json_test_with_header` | No | Returns sample JSON with a custom response header |
| GET | `/db_test` | No | Runs a test query against the database |
| GET | `/coroutine_test` | No | Tests coroutine behaviour via a proxied internal request |
| GET | `/html_test` | No | Renders a basic HTML test page |
| GET | `/html_webresponse_test` | No | Renders an HTML page using the app layout |
| GET | `/legacy-login` | No | Renders legacy server-side login form |
| POST | `/login` | No | Legacy login submit; redirects to `/secret` on success |
| POST | `/api/signup` | No | Creates an account and sends verification instructions (`{ email, password, name?, tosAccepted }`) |
| POST | `/api/verify-email` | No | Verifies an account email (`{ token }`) |
| POST | `/api/resend-verification` | No | Resends verification instructions (`{ email }`) |
| POST | `/api/forgot-password` | No | Requests password reset instructions (`{ email }`) |
| POST | `/api/reset-password` | No | Resets the password with a single-use token (`{ token, password }`) |
| POST | `/api/login` | No | SPA login endpoint (`{ email, password }`) |
| GET | `/api/me` | Session | Returns current authenticated user (`email`, `name`) |
| POST | `/api/logout` | No | Clears session and returns `{ success: true }` |
| POST | `/test_json` | No | Validates a JSON body and returns the parsed user or a validation error |
| GET | `/secret` | ✓ | Protected page showing logged-in user details |
| GET | `/logout` | ✓ | Clears the session and redirects to `/legacy-login` |
| GET | `/*` | No | Single Page Application — serves static files from `/public`, falling back to `index.html` |

### Account Endpoints

All account endpoints accept and return JSON.

| Method | Path | Request body | Responses |
|--------|------|--------------|-----------|
| POST | `/api/signup` | `{ "email": "...", "password": "...", "name": "...", "tosAccepted": true }` (`name` optional) | 202 generic accepted response; 422 validation error |
| POST | `/api/verify-email` | `{ "token": "<64 hex>" }` | 200 `{ success: true }`; 400 invalid or expired link; 422 missing token |
| POST | `/api/resend-verification` | `{ "email": "..." }` | 202 generic accepted response; 422 missing email |
| POST | `/api/forgot-password` | `{ "email": "..." }` | 202 generic accepted response for unknown, unverified, and verified addresses; 422 missing email |
| POST | `/api/reset-password` | `{ "token": "<64 hex>", "password": "..." }` | 200 `{ success: true }`; 400 invalid or expired link; 422 missing token or invalid password |
| POST | `/api/login` | `{ "email": "...", "password": "..." }` | 200 `{ success: true, userId }` and session cookie; 401 invalid credentials; 403 unverified email |
| GET | `/api/me` | none | 200 `{ success: true, user: { email, name, canAccessKitchen } }`; 401 not signed in |
| POST | `/api/logout` | none | 200 `{ success: true }` |

`POST /api/forgot-password` sends a reset link only for verified accounts.
`POST /api/reset-password` accepts one valid token once, clears all reset
tokens for the account, updates the BCrypt password hash, invalidates existing
account sessions, and does not create a new session. Malformed JSON returns 400.

### Internal Server (port 9876)

> These routes are only accessible within the server environment and are not exposed publicly.

| Method | Path | Description |
|--------|------|-------------|
| GET | `/random_number` | Returns a random number after a random delay (200–2000 ms) |
| GET | `/ping` | Health check — returns `pong` |
| POST | `/reverse` | Reverses the text body of the request |

## Database Migrations

SQL migrations are in `src/main/resources/db/migration/`. Format: `V{version}__{description}.sql`

### Troubleshooting Migrations

Rerun a failed migration:
```sql
DELETE FROM flyway_schema_history WHERE version = '{version}';
```

Mark migration as successful:
```sql
UPDATE flyway_schema_history SET success = true WHERE version = '{version}';
```
