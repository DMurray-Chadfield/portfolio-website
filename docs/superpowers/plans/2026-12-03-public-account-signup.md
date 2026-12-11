# Public Account Signup and Email Verification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Allow public visitors to create privacy-conscious accounts, prove email ownership through expiring single-use links, and log in only after verification.

**Architecture:** Extend the existing React SPA and Ktor API with an account service, transactional Kotliquery persistence, and provider-neutral SMTP email. Signup, verification, and resend are separate unauthenticated API operations; the existing encrypted `UserSession` is issued only by verified login. Existing Kitchen authorization remains an independent email whitelist.

**Tech Stack:** Kotlin, Ktor 2.1.2, Spring Security 5.7.3, Arrow, Gson, Kotliquery, Flyway, PostgreSQL/H2, BCrypt, Jakarta Mail, React 18, React Router 6, Vitest, Testing Library.

**Spec:** The approved design is reproduced inline under **Approved Design**; no separate specification file was requested.

## Global Constraints

- Use the existing Ktor `WebResponse` helpers, Kotliquery transactions, Arrow/sealed-class conventions, and repository no-comments style.
- Required signup data is email and password; name is optional and blank names are stored as `null`.
- Signup requires explicit Terms acceptance. The initial server-authoritative `termsVersion` is `2026-12-03`; new accounts store that version and `tosAcceptedAt`.
- Passwords must contain 8–72 UTF-8 bytes, must not be blank, and are stored only through the existing BCrypt hasher. Never log passwords, password hashes, raw verification tokens, or signup request bodies.
- Trim and lowercase account emails at every authentication/account boundary. V6 normalizes legacy emails and deliberately fails if that would collide; resolve collisions before production migration.
- New public accounts start with `emailVerifiedAt = null`. Signup, verification, and resend never create a `UserSession`.
- Verification tokens contain 32 random bytes encoded as 64 lowercase hex characters, expire after exactly 24 hours, and are persisted only as SHA-256 hashes. Verification is single-use and deletes all tokens for that user.
- Resend has a 60-second per-account cooldown. A resend creates an additional token without invalidating earlier unexpired links.
- Valid signup and resend requests return the same status/body whether the email is absent, verified, or unverified. Different information may be sent only to the owner of that email address.
- Existing accounts are marked verified by V6 so their current logins continue. Existing Terms version/timestamp remain `null` because they are unknown.
- All authentication paths must reject unverified users: `/api/login`, legacy `/login`, the Spring Security provider, `/api/me`, and Kitchen wrappers.
- Kitchen access remains whitelist-only; verification never grants Kitchen access.
- Production uses SMTP and fails fast on missing configuration. Local/test environments use log/fake senders; production cannot select the log sender.
- Email links use `/verify-email#token=<token>`, not a query parameter. The SPA clears the fragment immediately after reading it and verifies through POST.
- Privacy/Terms content and a manual deletion process are launch requirements. Self-service deletion/export, password reset, email change, social login, MFA, and CAPTCHA are non-goals.
- HTTPS and edge/proxy rate limiting are deployment requirements. Do not add spoofable app-side IP limiting without knowing the trusted-proxy topology.

## Approved Design

### Flow and data

A visitor submits email, password, optional name, and Terms acceptance. The API creates an unverified user and sends a verification message; it does not log the visitor in. The visitor opens a 24-hour link, the SPA posts the raw token to the API, and successful verification directs them to login. Only then does the existing encrypted-cookie session flow begin.

V6 adds `email_verified_at`, `tos_version`, and `tos_accepted_at` to `user_t`, plus an `email_verification_token_t` table. Tokens have a cascading user foreign key, a unique SHA-256 hash, creation time, and expiration time. Existing users are grandfathered as verified; new users are unverified.

### API behavior

Add `POST /api/signup`, `POST /api/verify-email`, and `POST /api/resend-verification`. Malformed JSON returns 400 and field-validation failures return 422. Valid signup/resend requests return 202 with an identical generic message for every account state. Verification returns 200 only for a valid unexpired token and 400 for invalid, expired, or already-used tokens.

New users receive verification email. Existing unverified users receive another verification email only after the cooldown. Existing verified users receive an account-exists email with a login link. Missing addresses cause no email. SMTP runs after the database transaction commits; delivery failure leaves the unverified account/token available for resend and never exposes secrets.

### Privacy and abuse controls

Add `/privacy` and `/terms`, linked from signup and a site-wide footer. Privacy copy describes email, optional name, password hashing, Terms metadata, verification tokens, essential session cookies, account retention/deletion, SMTP/hosting providers, the privacy contact, and the existing Google Fonts request. A documented manual deletion runbook uses verified deletion requests and database deletion; token rows cascade and Kitchen actor IDs become `null` under the existing foreign keys.

Production requires approved legal copy, privacy contact/provider values, public base URL, SMTP credentials, HTTPS, and edge rate limits. Recommended starting edge limits are 5 signup attempts/15 minutes/IP, 5 resend attempts/15 minutes/IP, 10 login attempts/5 minutes/IP, and 20 verification attempts/15 minutes/IP, supplemented by the 60-second per-account resend cooldown.

## Review Focus

1. **Concurrent normalized-email signup:** two simultaneous requests may create only one row, both receive the generic accepted result, and the unique-constraint loser follows the existing-account path — pinned by `concurrentSignupCreatesOneAccount` in Task 3.
2. **SMTP failure after commit:** account/token state survives, no secret is logged, the caller receives the generic result, and a later resend can succeed — pinned by `signupDeliveryFailurePersistsResolvableAccount` in Task 3 and `resendDeliveryFailureDoesNotInvalidateEarlierToken` in Task 4.
3. **Expiry, replay, and verification races:** a token is invalid at `expiresAt == now`, only one concurrent verification succeeds, and all user tokens are deleted after success — pinned by `verificationRejectsExpiryBoundary`, `concurrentVerificationSucceedsOnce`, and `verificationDeletesAllUserTokens` in Task 4.
4. **Hostile field sizes and encodings:** UTF-8 passwords at 7/8/72/73 bytes, 255/256-character names/emails, whitespace, JSON nulls, and wrong JSON types produce deterministic validation without inserts — pinned by `signupValidationUsesUtf8Boundaries`, `signupValidationNormalizesEmailAndChecksLength`, and `optionalNameBecomesNullWhenBlankAndRejects256Characters` in Task 3 and `malformedAndWrongTypedJsonReturns400Or422` in Task 5.
5. **Account enumeration:** absent, verified, and unverified emails receive identical public signup/resend status/body while only email content differs — pinned by `signupResponsesDoNotRevealAccountState` and `resendResponsesDoNotRevealAccountState` in Task 5.

---

### Task 1: Verification-Aware Schema and Authentication

**Files:**
- Create: `src/main/resources/db/migration/common/V6__add_account_verification.sql`
- Modify: `src/main/resources/db/migration/h2/R__insert_into_user.sql`
- Modify: `src/main/resources/db/migration/postgres/R__insert_into_user.sql`
- Modify: `src/main/kotlin/kotlinbook/domain/User.kt`
- Modify: `src/main/kotlin/kotlinbook/Auth.kt`
- Modify: `src/main/kotlin/kotlinbook/Ktor.kt`
- Modify: `src/main/kotlin/kotlinbook/WebappSecurityConfig.kt`
- Modify: `src/main/kotlin/kotlinbook/web/KitchenAccess.kt`
- Test: `src/test/kotlin/kotlinbook/UserTest.kt`
- Test: `src/test/kotlin/kotlinbook/AuthApiTest.kt`
- Test fixtures: `src/test/kotlin/kotlinbook/KitchenApiTest.kt`, `KitchenExportTest.kt`, `ShoppingCompletionTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  sealed class AuthenticationResult {
      data class Success(val userId: Long) : AuthenticationResult()
      object EmailNotVerified : AuthenticationResult()
      object InvalidCredentials : AuthenticationResult()
  }

  fun normalizeAccountEmail(value: String): String

  fun authenticateUser(
      dbSession: Session,
      email: String,
      passwordText: String
  ): AuthenticationResult

  fun createUser(
      dbSession: Session,
      email: String,
      name: String?,
      passwordText: String,
      tosAccepted: Boolean = false,
      emailVerifiedAt: ZonedDateTime? = null,
      tosVersion: String? = null,
      tosAcceptedAt: ZonedDateTime? = null
  ): Long
  ```
- `User` gains nullable `emailVerifiedAt`, `tosVersion`, and `tosAcceptedAt`; `User.fromRow` reads the corresponding snake-case columns.

- [ ] **Step 1: Write failing model/authentication tests**
  - `emailNormalizationTrimsAndLowercases`: `" User@Example.COM "` becomes `user@example.com`.
  - `createUserRoundTripsVerificationAndTermsMetadata`: all three new values survive `getUser`.
  - `authenticateVerifiedUserReturnsSuccess`: a user with non-null `emailVerifiedAt` and correct password returns `Success(userId)`.
  - `authenticateUnverifiedUserReturnsEmailNotVerified`: correct password does not authenticate.
  - `authenticateRejectsWrongPasswordAndUnknownEmail`: both return `InvalidCredentials`.
  - `createUserDefaultsToUnverified`: omitted verification metadata leaves `emailVerifiedAt = null`.
  - `repeatableSeedUserIsVerifiedOnFreshDatabase`: the seeded `august@crud.business` account has non-null `emailVerifiedAt` after a clean Flyway migration.
- [ ] **Step 2: Write failing API/session tests**
  - `loginReturns403CodeForUnverifiedUser`: valid credentials return 403 with `success=false` and `code=EMAIL_NOT_VERIFIED`, with no `user-session` cookie.
  - `loginVerifiedUserStillReturnsSession`: existing success behavior remains 200.
  - `meRejectsSessionWhoseUserBecameUnverified`: log in while verified, set `email_verified_at=NULL`, then `/api/me` returns 401 and clears the session.
  - `kitchenGuardRejectsSessionWhoseUserBecameUnverified`: the same stale session receives 401 rather than Kitchen data.
  - Update every existing test fixture that logs in to pass an explicit non-null `emailVerifiedAt`; leave repository-only fixtures unverified unless their behavior requires verification.
- [ ] **Step 3: Run focused tests to verify failure**

  Run:
  ```bash
  ./gradlew test --tests "kotlinbook.UserTest" --tests "kotlinbook.AuthApiTest"
  ```
  Expected: compilation/test failure because V6 columns and `AuthenticationResult` do not exist.

- [ ] **Step 4: Implement V6 and the verified-auth invariant**
  - In V6, add the three nullable `user_t` columns, normalize existing emails with `LOWER(TRIM(email))`, and set existing rows’ `email_verified_at=now()`.
  - Create `email_verification_token_t` with `id BIGSERIAL PRIMARY KEY`, cascading `user_id`, unique `token_hash CHAR(64)`, non-null `created_at`, non-null `expires_at`, and an index on `user_id`.
  - Update both repeatable seed migrations to supply `email_verified_at=now()` for fresh databases; PostgreSQL conflict handling must preserve an already-verified timestamp rather than reset it on every repeatable migration.
  - Implement the interfaces above. `authenticateUser` verifies BCrypt first, then distinguishes unverified from verified users; unknown email/wrong password share `InvalidCredentials`.
  - Map only `Success` to authentication in `/api/login`, legacy `/login`, and the Spring provider. API unverified responses use 403 with `error="Email is not verified"` and `code="EMAIL_NOT_VERIFIED"`; legacy/Spring deny without issuing a session.
  - Treat a null `emailVerifiedAt` like an invalid session in `/api/me` and both Kitchen wrappers: clear `UserSession` and return 401.
- [ ] **Step 5: Run authentication and affected Kitchen tests**

  Run:
  ```bash
  ./gradlew test --tests "kotlinbook.UserTest" --tests "kotlinbook.AuthApiTest" --tests "kotlinbook.KitchenApiTest" --tests "kotlinbook.KitchenExportTest" --tests "kotlinbook.ShoppingCompletionTest"
  ```
  Expected: PASS.

- [ ] **Step 6: Commit**
  ```bash
  git add src/main/resources/db/migration src/main/kotlin/kotlinbook src/test/kotlin/kotlinbook
  git commit -m "feat: require verified users for authentication"
  ```

### Task 2: SMTP Configuration and Email Senders

**Files:**
- Modify: `build.gradle.kts`
- Modify: `src/main/kotlin/kotlinbook/WebappConfig.kt`
- Modify: `src/main/resources/app.conf`
- Modify: `src/main/resources/app-local.conf`
- Modify: `src/main/resources/app-test.conf`
- Modify: `src/main/resources/app-production.conf`
- Create: `src/main/kotlin/kotlinbook/account/EmailSender.kt`
- Create: `src/main/kotlin/kotlinbook/account/SmtpEmailSender.kt`
- Test: `src/test/kotlin/kotlinbook/EmailSenderTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  data class AccountEmail(
      val to: String,
      val subject: String,
      val text: String
  )

  interface EmailSender {
      fun send(message: AccountEmail)
  }

  fun createEmailSender(config: WebappConfig): EmailSender
  ```
- Add `publicBaseUrl`, `emailFrom`, `emailDelivery`, `smtpHost`, `smtpPort`, `smtpUsername`, `smtpPassword`, `smtpStartTls`, and `termsVersion` to `WebappConfig`.

- [ ] **Step 1: Write failing sender-factory tests**
  - `logModeCreatesLogSender` for local/test configuration.
  - `smtpModeRequiresHostFromAndBaseUrl`: each blank required value throws `IllegalArgumentException`.
  - `unsupportedEmailDeliveryModeFails` rather than silently logging.
  - `smtpModeUsesConfiguredPortAndTls`: an SMTP sender is created with port 587 and STARTTLS enabled.
- [ ] **Step 2: Run tests to verify failure**

  Run: `./gradlew test --tests "kotlinbook.EmailSenderTest"`
  Expected: compilation failure because sender types/config fields do not exist.

- [ ] **Step 3: Implement configuration and senders**
  - Add `com.sun.mail:jakarta.mail:2.0.1` to runtime dependencies.
  - Base/local/test config uses `emailDelivery=log`, `publicBaseUrl=http://localhost:4207`, a local sender address, port 587, STARTTLS true, and `termsVersion=2026-12-03`.
  - Production hardcodes `emailDelivery=smtp` and reads public URL, sender, host, port, username, password, and STARTTLS from `KOTLINBOOK_PUBLIC_BASE_URL`, `KOTLINBOOK_EMAIL_FROM`, and `KOTLINBOOK_SMTP_*` substitutions.
  - `LogEmailSender` is explicitly development-only and logs the complete message so local verification links are usable.
  - `SmtpEmailSender` sends a plain-text `AccountEmail` through Jakarta Mail using the configured credentials/TLS. Validate required values at construction.
- [ ] **Step 4: Run sender and configuration tests**

  Run: `./gradlew test --tests "kotlinbook.EmailSenderTest" --tests "kotlinbook.AuthApiTest"`
  Expected: PASS; existing two-argument application setup still works.

- [ ] **Step 5: Commit**
  ```bash
  git add build.gradle.kts src/main/kotlin/kotlinbook/WebappConfig.kt src/main/kotlin/kotlinbook/account src/main/resources src/test/kotlin/kotlinbook/EmailSenderTest.kt
  git commit -m "feat: add configurable account email delivery"
  ```

### Task 3: Signup Validation, Persistence, and Registration Service

**Files:**
- Create: `src/main/kotlin/kotlinbook/domain/Account.kt`
- Create: `src/main/kotlin/kotlinbook/db/AccountRepository.kt`
- Create: `src/main/kotlin/kotlinbook/account/VerificationTokens.kt`
- Create: `src/main/kotlin/kotlinbook/account/AccountService.kt`
- Modify: `src/main/kotlin/kotlinbook/web/validation/ValidationUtil.kt`
- Test: `src/test/kotlin/kotlinbook/SignupValidationTest.kt`
- Test: `src/test/kotlin/kotlinbook/AccountServiceTest.kt`
- Test support: `src/test/kotlin/kotlinbook/util/FakeEmailSender.kt`

**Interfaces:**
- Consumes: Task 1 `createUser`/email normalization and Task 2 `AccountEmail`/`EmailSender`.
- Produces:
  ```kotlin
  data class SignupInput(
      val email: String?,
      val password: String?,
      val name: String?,
      val tosAccepted: Boolean?
  )

  sealed class SignupResult {
      object Accepted : SignupResult()
      data class Invalid(val error: String) : SignupResult()
  }

  class AccountService(
      private val dataSource: DataSource,
      private val emailSender: EmailSender,
      private val config: WebappConfig,
      private val clock: Clock = Clock.systemUTC(),
      private val tokenGenerator: () -> String = { getRandomBytesHex(32) }
  ) {
      suspend fun signup(input: SignupInput): SignupResult
      internal suspend fun deliverVerification(user: User, respectCooldown: Boolean)
  }

  fun hashVerificationToken(rawToken: String): String
  ```
- Repository functions: `findUserByEmail`, `insertEmailVerificationToken`, `latestEmailVerificationTokenCreatedAt`, and `deleteExpiredEmailVerificationTokens`, using `Session`/`TransactionalSession` consistently with existing repositories.

- [ ] **Step 1: Write failing validation tests**
  - `signupValidationUsesUtf8Boundaries`: reject 7- and 73-byte passwords; accept 8 and 72 bytes, including multibyte characters; never trim password content.
  - `signupValidationRejectsBlankPasswordAndMissingTerms`.
  - `signupValidationNormalizesEmailAndChecksLength`: trim/lowercase valid input; reject whitespace, missing basic address shape, and more than 255 characters.
  - `optionalNameBecomesNullWhenBlankAndRejects256Characters`; exactly 255 characters is accepted.
- [ ] **Step 2: Write failing registration service tests**
  - `newSignupPersistsUnverifiedUserAndTermsMetadata`: optional name semantics, normalized email, BCrypt hash, null verification timestamp, configured Terms version, and injected-clock timestamp.
  - `newSignupSendsOnlyVerificationEmail`: fake sender receives `Verify your account` at the normalized address and a `/verify-email#token=<64 hex>` URL; message contains no password/hash.
  - `signupStoresOnlySha256TokenHash`: database hash equals `hashVerificationToken(rawToken)` and differs from the raw token; expiry is exactly `createdAt + 24h`.
  - `duplicateVerifiedSignupDoesNotChangeCredentials`: name/password/Terms metadata remain unchanged and the owner receives `Account already registered` with a login link.
  - `duplicateUnverifiedSignupDoesNotChangeCredentials`: existing values remain unchanged and resend cooldown is respected.
  - `signupDeliveryFailurePersistsResolvableAccount`: throwing sender does not roll back the account/token or propagate an API-visible failure.
  - `concurrentSignupCreatesOneAccount`: two coroutines using differently cased/whitespace variants both return `Accepted`; exactly one user exists and no unique-constraint exception escapes.
- [ ] **Step 3: Run tests to verify failure**

  Run:
  ```bash
  ./gradlew test --tests "kotlinbook.SignupValidationTest" --tests "kotlinbook.AccountServiceTest"
  ```
  Expected: compilation/test failure because account service/repository types do not exist.

- [ ] **Step 4: Implement validation and registration**
  - Extend the existing validation functions with the exact email/name/password/Terms rules; keep validation reusable by the API.
  - Implement token generation/hash helpers with `SecureRandom` through `getRandomBytesHex(32)` and SHA-256 hex encoding.
  - Implement signup as a transaction that either inserts an unverified user plus initial token or follows the existing-account path. Commit before invoking SMTP with `Dispatchers.IO`.
  - Send verification/account-exists messages from committed state. Catch sender failures, log only a non-secret error summary, and return `Accepted`.
  - Handle normalized unique-key races by reloading the existing user and following the duplicate path; never expose SQL exceptions through the service result.
  - Implement the 60-second cooldown for duplicate unverified delivery and opportunistically delete tokens whose `expiresAt <= now`.
- [ ] **Step 5: Run focused tests**

  Run:
  ```bash
  ./gradlew test --tests "kotlinbook.SignupValidationTest" --tests "kotlinbook.AccountServiceTest" --tests "kotlinbook.UserTest"
  ```
  Expected: PASS.

- [ ] **Step 6: Commit**
  ```bash
  git add src/main/kotlin/kotlinbook/domain/Account.kt src/main/kotlin/kotlinbook/db/AccountRepository.kt src/main/kotlin/kotlinbook/account src/main/kotlin/kotlinbook/web/validation/ValidationUtil.kt src/test/kotlin/kotlinbook
  git commit -m "feat: add account registration workflow"
  ```

### Task 4: Verification and Resend Workflows

**Files:**
- Modify: `src/main/kotlin/kotlinbook/domain/Account.kt`
- Modify: `src/main/kotlin/kotlinbook/db/AccountRepository.kt`
- Modify: `src/main/kotlin/kotlinbook/account/AccountService.kt`
- Test: `src/test/kotlin/kotlinbook/AccountServiceTest.kt`

**Interfaces:**
- Consumes: Task 3 service constructor, `deliverVerification(user, respectCooldown)`, token repository/hash helpers, and fake sender.
- Produces:
  ```kotlin
  sealed class VerifyEmailResult {
      object Verified : VerifyEmailResult()
      object InvalidOrExpired : VerifyEmailResult()
  }

  // Add these members to AccountService:
  suspend fun verifyEmail(rawToken: String): VerifyEmailResult
  suspend fun resendVerification(email: String)
  ```
- Add repository operations to find a token row `FOR UPDATE`, delete all tokens for a user, and set `email_verified_at` to the supplied timestamp.

- [ ] **Step 1: Write failing verification tests**
  - `validTokenMarksUserVerifiedAtInjectedTime` and returns `Verified`.
  - `verificationRejectsMalformedUnknownAndBlankTokens` without changing users.
  - `verificationRejectsExpiryBoundary`: tokens with `expiresAt == now` and `expiresAt < now` return `InvalidOrExpired`.
  - `verificationDeletesAllUserTokens`: after success no active or expired tokens remain for that user.
  - `reusedTokenReturnsInvalidOrExpired` and cannot alter the original verification timestamp.
  - `concurrentVerificationSucceedsOnce`: two coroutines using the same raw token produce exactly one `Verified`.
- [ ] **Step 2: Write failing resend tests**
  - `resendMissingAndVerifiedAddressesSendsNoVerificationToken`: missing addresses send nothing; verified owners may receive only the account-exists/login message.
  - `resendWithinSixtySecondsSendsNothing` and creates no token.
  - `resendAfterCooldownCreatesAdditionalTokenWithoutInvalidatingEarlierLink`: both raw tokens remain usable until one succeeds.
  - `resendNormalizesEmail` and returns without exposing account state.
  - `resendDeliveryFailureDoesNotInvalidateEarlierToken`: a throwing sender leaves the earlier token able to verify and does not propagate an error.
- [ ] **Step 3: Run tests to verify failure**

  Run: `./gradlew test --tests "kotlinbook.AccountServiceTest"`
  Expected: compilation/test failure because verification/resend methods do not exist.

- [ ] **Step 4: Implement verification and resend**
  - Reject malformed raw tokens before hashing/querying. Hash valid raw tokens and lock the matching row inside a transaction.
  - Treat `expiresAt <= now` as expired, remove expired rows, and return `InvalidOrExpired`.
  - On success, set `email_verified_at` once, delete every token for the user, commit, and return `Verified`. A second/replayed request finds no token.
  - Implement resend using normalized email, generic no-op behavior for missing users, account-exists mail for verified users, and `deliverVerification(user, respectCooldown=true)` for unverified users.
  - Never invalidate previous unexpired tokens merely because a resend was requested; successful verification removes them all.
- [ ] **Step 5: Run account and authentication tests**

  Run:
  ```bash
  ./gradlew test --tests "kotlinbook.AccountServiceTest" --tests "kotlinbook.AuthApiTest" --tests "kotlinbook.UserTest"
  ```
  Expected: PASS.

- [ ] **Step 6: Commit**
  ```bash
  git add src/main/kotlin/kotlinbook/domain/Account.kt src/main/kotlin/kotlinbook/db/AccountRepository.kt src/main/kotlin/kotlinbook/account/AccountService.kt src/test/kotlin/kotlinbook/AccountServiceTest.kt
  git commit -m "feat: verify and resend account emails"
  ```

### Task 5: Public Account API and Application Wiring

**Files:**
- Create: `src/main/kotlin/kotlinbook/web/AccountRoutes.kt`
- Modify: `src/main/kotlin/kotlinbook/Ktor.kt:74-86,272`
- Test: `src/test/kotlin/kotlinbook/AccountApiTest.kt`

**Interfaces:**
- Consumes: Task 2 `createEmailSender`; Task 3/4 `AccountService`, `SignupInput`, `SignupResult`, and `VerifyEmailResult`.
- Produces:
  ```kotlin
  fun Route.accountRoutes(accountService: AccountService)

  fun Application.createKtorApplication(
      webappConfig: WebappConfig,
      dataSource: DataSource,
      accountService: AccountService = AccountService(
          dataSource,
          createEmailSender(webappConfig),
          webappConfig
      )
  )
  ```
- API JSON success response for accepted signup/resend:
  ```json
  {"success":true,"message":"If the email is eligible, verification instructions will be sent."}
  ```

- [ ] **Step 1: Write failing API contract tests**
  - `malformedAndWrongTypedJsonReturns400Or422`: malformed JSON returns 400; null/missing fields and wrong primitive/object types never cause an unhandled 500 or database insert.
  - `signupValidationFailureReturns422` for missing Terms, bad email, and password boundaries.
  - `signupResponsesDoNotRevealAccountState`: absent, verified, and unverified addresses all receive byte-equivalent JSON and status 202.
  - `resendResponsesDoNotRevealAccountState`: the same three states receive identical 202 JSON.
  - `verifyRejectsBlankInvalidExpiredAndReusedTokens`: blank fields return 422; invalid/expired/reused validly formatted tokens return 400 with `Verification link is invalid or expired`.
  - `accountEndpointsDoNotIssueSessionCookies`: signup, resend, and verify responses contain no new `user-session` cookie.
  - `completeSignupVerifyLoginFlow`: capture the fake email’s fragment token, verify with 200, log in with 200, and fetch `/api/me` with 200; `canAccessKitchen=false` for a non-whitelisted public user.
- [ ] **Step 2: Run API tests to verify failure**

  Run: `./gradlew test --tests "kotlinbook.AccountApiTest"`
  Expected: 404/compilation failure because account routes do not exist.

- [ ] **Step 3: Implement routes and dependency injection**
  - Parse nullable DTOs with Gson inside `runCatching`, matching existing login malformed-payload handling. DTO fields are `email`, `password`, `name`, `tosAccepted`, `token` as appropriate.
  - Register the three POST routes through `accountRoutes`; do not add GET mutation endpoints.
  - Map `SignupResult.Invalid` to 422, `Accepted` to the exact generic 202 response, `Verified` to 200/`success=true`, and `InvalidOrExpired` to the fixed 400 error above.
  - Resend ignores internal account state and always returns the generic 202 response after valid request parsing.
  - Add the optional `accountService` constructor parameter above so production uses the configured SMTP sender while tests inject deterministic clock/token/fake email without changing existing two-argument callers.
  - Register account routes before `singlePageApplication` and make no session calls in them.
- [ ] **Step 4: Run account and existing API tests**

  Run:
  ```bash
  ./gradlew test --tests "kotlinbook.AccountApiTest" --tests "kotlinbook.AccountServiceTest" --tests "kotlinbook.AuthApiTest" --tests "kotlinbook.KitchenApiTest"
  ```
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/kotlin/kotlinbook/web/AccountRoutes.kt src/main/kotlin/kotlinbook/Ktor.kt src/test/kotlin/kotlinbook/AccountApiTest.kt
  git commit -m "feat: expose public account signup API"
  ```

### Task 6: Frontend Account API Client and Login Error Codes

**Files:**
- Create: `frontend/src/lib/account/api.js`
- Create: `frontend/src/lib/account/api.test.js`
- Modify: `frontend/src/context/AuthContext.jsx`
- Test: `frontend/src/context/AuthContext.test.jsx`

**Interfaces:**
- Consumes: Task 5 JSON endpoints and `EMAIL_NOT_VERIFIED` login code.
- Produces:
  ```javascript
  signup({ email, password, name, tosAccepted })
  verifyEmail(token)
  resendVerification(email)
  ```
- Each returns a Promise for `{ success, error, code, message }`; `AuthContext.login` failures also preserve `code`.

- [ ] **Step 1: Write failing API-client tests**
  - Assert exact POST paths, JSON bodies, `Content-Type`, and `credentials:"include"` for all three functions.
  - Blank optional name is sent as `null`; Terms is a Boolean; verification sends only `{token}`.
  - Successful responses expose `success` and generic `message` without changing auth state.
  - HTTP errors expose server `error`/`code`; invalid JSON falls back to `Request failed (<status>)`; rejected fetch returns `Network error`.
- [ ] **Step 2: Write failing AuthContext login test**
  - A 403 payload `{success:false,error:"Email is not verified",code:"EMAIL_NOT_VERIFIED"}` returns that code and does not call `/api/me` or set a user.
- [ ] **Step 3: Run frontend tests to verify failure**

  Run:
  ```bash
  cd frontend && npm test -- src/lib/account/api.test.js src/context/AuthContext.test.jsx
  ```
  Expected: module/import or assertion failure.

- [ ] **Step 4: Implement the client and login result**
  - Use one small JSON-request helper inside `api.js`; parse response text defensively like the existing login implementation.
  - Keep these account operations outside `AuthProvider` user state because none establishes a session.
  - Add `code: payload.code ?? null` to login failures while preserving current success/logout behavior.
- [ ] **Step 5: Run focused tests**

  Run the Step 3 command. Expected: PASS.

- [ ] **Step 6: Commit**
  ```bash
  git add frontend/src/lib/account frontend/src/context/AuthContext.jsx frontend/src/context/AuthContext.test.jsx
  git commit -m "feat: add frontend account API client"
  ```

### Task 7: Signup, Resend, and Login Navigation

**Files:**
- Create: `frontend/src/pages/SignupPage.jsx`
- Create: `frontend/src/pages/ResendVerificationPage.jsx`
- Create: `frontend/src/pages/SignupPage.test.jsx`
- Create: `frontend/src/pages/ResendVerificationPage.test.jsx`
- Create: `frontend/src/pages/LoginPage.test.jsx`
- Modify: `frontend/src/pages/LoginPage.jsx`
- Modify: `frontend/src/pages/LandingPage.jsx`
- Modify: `frontend/src/components/Navbar.jsx`
- Modify: `frontend/src/App.jsx`
- Modify: `frontend/src/index.css`
- Test: `frontend/src/pages/LandingPage.test.jsx`, `frontend/src/components/Navbar.test.jsx`, `frontend/src/App.test.jsx`

**Interfaces:**
- Consumes: Task 6 `signup`, `resendVerification`, and login error codes.
- Produces routes `/signup` and `/resend-verification`; resend accepts optional router state `{email}` and login accepts `{verified: true}` for Task 8.

- [ ] **Step 1: Write failing signup/resend tests**
  - Signup renders optional Name, required Email/Password/Terms, `autoComplete="new-password"`, and real Links to `/terms` and `/privacy`.
  - Blank name submits `name:null`; trimmed normalized handling remains server-side and no password is stored in component success state.
  - Successful signup swaps to `Check your inbox`, shows the generic message, and offers resend/login links without calling `/api/me` or navigating to `/profile`.
  - Validation/network errors use `role="alert"`; submit controls disable while pending.
  - Resend prefills router-state email, displays the same generic success for every API-accepted response, and exposes signup/login links.
  - Authenticated visitors to either page are redirected to `/profile`.
- [ ] **Step 2: Write failing navigation/login tests**
  - Anonymous navbar contains both Login and Sign up; authenticated navbar does not show Sign up.
  - Landing’s primary anonymous action is `Create account` targeting `/signup`.
  - Login links to signup; `EMAIL_NOT_VERIFIED` failures show a resend link carrying the entered email.
  - Login with router state `{verified:true}` shows `Email verified. You can now log in.`; successful login still honors `nextPath`.
- [ ] **Step 3: Run focused frontend tests to verify failure**

  Run:
  ```bash
  cd frontend && npm test -- src/pages/SignupPage.test.jsx src/pages/ResendVerificationPage.test.jsx src/pages/LoginPage.test.jsx src/components/Navbar.test.jsx src/pages/LandingPage.test.jsx src/App.test.jsx
  ```
  Expected: missing routes/components or assertion failure.

- [ ] **Step 4: Implement pages, routes, and navigation**
  - Mirror the existing login panel/form structure and accessibility labels. Use `type="email"`, suitable autocomplete values, a required Terms checkbox, and a separate privacy-notice sentence rather than privacy consent.
  - On accepted signup retain only the submitted email for the check-inbox/resend UI; clear the password field and do not refresh auth.
  - Add `/signup` and `/resend-verification` before the catch-all route. Preserve all Kitchen routes/guards.
  - Add the anonymous navigation/landing/login links and verified/unverified login messages. Reuse login CSS with minimal signup checkbox, inline-link, and status styles.
- [ ] **Step 5: Run focused tests and lint**

  Run:
  ```bash
  cd frontend && npm test -- src/pages/SignupPage.test.jsx src/pages/ResendVerificationPage.test.jsx src/pages/LoginPage.test.jsx src/components/Navbar.test.jsx src/pages/LandingPage.test.jsx src/App.test.jsx && npm run lint
  ```
  Expected: PASS with no lint errors.

- [ ] **Step 6: Commit**
  ```bash
  git add frontend/src
  git commit -m "feat: add public signup and resend pages"
  ```

### Task 8: Fragment-Based Email Verification Page

**Files:**
- Create: `frontend/src/pages/VerifyEmailPage.jsx`
- Create: `frontend/src/pages/VerifyEmailPage.test.jsx`
- Modify: `frontend/src/App.jsx`
- Modify: `frontend/src/index.css`

**Interfaces:**
- Consumes: Task 6 `verifyEmail(token)` and Task 7 login/resend router states.
- Produces route `/verify-email`; input links are `/verify-email#token=<64 lowercase hex>`.

- [ ] **Step 1: Write failing verification-page tests**
  - `readsFragmentAndPostsOnlyRawToken`: given `#token=<64 hex>`, the API mock receives exactly that token and never a full URL/query string.
  - `clearsFragmentImmediatelyAndSubmitsOnceInStrictMode`: after render, `window.location.hash` is empty and a StrictMode double-effect still produces one request.
  - `validVerificationLinksToLogin`: success renders a confirmation and `Continue to login` Link with `{verified:true}` state; it does not create a session or navigate automatically.
  - `missingMalformedRejectedAndExpiredTokensShowRecovery`: missing/invalid input and API rejection show the fixed invalid/expired message plus a resend link.
  - `networkFailureShowsErrorWithoutRetryStorm`: failure displays an error and does not repeatedly issue requests.
- [ ] **Step 2: Run tests to verify failure**

  Run: `cd frontend && npm test -- src/pages/VerifyEmailPage.test.jsx src/App.test.jsx`
  Expected: missing component/route failure.

- [ ] **Step 3: Implement the verification page**
  - Parse the token from `window.location.hash`, validate exactly 64 lowercase hex characters, retain it in a ref, and clear the fragment with `history.replaceState` before the request.
  - Guard the effect with a ref so React 18 StrictMode cannot submit twice.
  - Render explicit verifying, success, and invalid/expired/network states. Success links to login with `{verified:true}`; failure links to resend. Do not call `AuthContext.login` or set a session.
  - Register `/verify-email` before the SPA catch-all and reuse existing status/auth-panel styling.
- [ ] **Step 4: Run all account frontend tests**

  Run:
  ```bash
  cd frontend && npm test -- src/pages/VerifyEmailPage.test.jsx src/pages/SignupPage.test.jsx src/pages/ResendVerificationPage.test.jsx src/pages/LoginPage.test.jsx src/lib/account/api.test.js src/App.test.jsx
  ```
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add frontend/src/pages/VerifyEmailPage.jsx frontend/src/pages/VerifyEmailPage.test.jsx frontend/src/App.jsx frontend/src/index.css
  git commit -m "feat: add email verification page"
  ```

### Task 9: Privacy, Terms, Operational Documentation, and Release Verification

**Files:**
- Create: `frontend/src/content/legal.js`
- Create: `frontend/src/pages/PrivacyPage.jsx`
- Create: `frontend/src/pages/TermsPage.jsx`
- Create: `frontend/src/components/Footer.jsx`
- Create: `frontend/src/pages/LegalPages.test.jsx`
- Modify: `frontend/src/App.jsx`
- Modify: `frontend/src/index.css`
- Modify: `.env.example`
- Modify: `README.md`
- Test: `frontend/src/App.test.jsx`

**Interfaces:**
- Consumes: the configured legal contact/provider build values below and the backend `termsVersion=2026-12-03`.
- Produces routes `/privacy` and `/terms` and a site-wide footer linking both.
- `legal.js` reads `VITE_PRIVACY_CONTACT_EMAIL`, `VITE_PRIVACY_HOSTING_PROVIDER`, and `VITE_PRIVACY_EMAIL_PROVIDER`, with visibly marked `Not configured` fallbacks; its exported `termsVersion` is exactly `2026-12-03`.

- [ ] **Step 1: Write failing legal/footer tests**
  - Privacy lists email, optional name, BCrypt password storage, account creation/update timestamps, Terms version/time, hashed 24-hour verification tokens, essential session cookie, retention/deletion, SMTP/hosting providers and their standard logs, privacy contact, and Google Fonts.
  - Missing provider/contact build values render `Not configured` rather than fabricated details; supplied values render the configured text.
  - Terms displays version/effective date `2026-12-03` and does not claim Privacy is accepted as marketing consent.
  - App renders footer Links to `/privacy` and `/terms` at `/`, `/login`, `/signup`, and `/family-tree`; existing family-tree layout class assertions remain true.
- [ ] **Step 2: Run tests to verify failure**

  Run: `cd frontend && npm test -- src/pages/LegalPages.test.jsx src/App.test.jsx`
  Expected: missing legal content/footer failure.

- [ ] **Step 3: Implement legal pages and footer**
  - Keep the baseline copy factual and limited to actual behavior. Disclose the existing Google Fonts stylesheet request rather than silently adding a new third party.
  - Render configured contact/provider values from `legal.js`; `Not configured` is a deployment blocker, not acceptable public copy.
  - Add static `/privacy` and `/terms` routes and a semantic footer visible site-wide. Preserve responsive/family-tree behavior.
- [ ] **Step 4: Document configuration, migration, rate limits, and deletion**
  - Add all SMTP/public-base-URL variables and the three `VITE_PRIVACY_*` values to `.env.example` without real secrets. Clearly separate runtime backend variables from build-time frontend variables.
  - Update README’s environment table, local log-email workflow, and production startup behavior. State explicitly that `VITE_PRIVACY_*` values must be present when running the frontend/JAR/Docker-image build; supplying them only to `docker run` cannot change an already-built bundle.
  - Document the pre-V6 collision query; it must return no rows before migration:
    ```sql
    SELECT LOWER(TRIM(email)), COUNT(*)
    FROM user_t
    GROUP BY LOWER(TRIM(email))
    HAVING COUNT(*) > 1;
    ```
  - Require a database backup/staging migration and verification that legacy accounts have non-null `email_verified_at` before rollout.
  - Document the recommended edge limits from Approved Design and require HTTPS at the actual proxy/platform; do not claim the repository configures an unknown proxy.
  - Add a manual deletion runbook: verify the requester controls the account email, take the required backup, delete the normalized `user_t` row in a transaction, rely on token `CASCADE` and Kitchen actor `SET NULL`, confirm deletion, and apply the documented backup-retention policy.
- [ ] **Step 5: Run the complete automated verification suite**

  Run:
  ```bash
  ./gradlew test
  cd frontend && npm test && npm run lint && npm run build
  cd .. && ./gradlew shadowJar
  ```
  Expected: all backend/frontend tests pass, lint has no errors, and frontend/JAR builds succeed.

- [ ] **Step 6: Perform running-app and provider checks**
  - Start local `./gradlew run`; create an account with blank optional name, use the development log link, verify, and log in. Confirm pre-verification login fails, a verified non-whitelisted user has `canAccessKitchen=false`, and logout/session refresh behave normally.
  - With production-like SMTP configuration, smoke-test real delivery, 24-hour link generation, resend cooldown, invalid/expired-link recovery, and the account-exists email. Do not use the log sender in production.
  - Replace every `Not configured` legal value, approve final legal copy, configure HTTPS/edge limits, and repeat the browser flow at the public base URL.
- [ ] **Step 7: Commit**
  ```bash
  git add .env.example README.md frontend/src
  git commit -m "docs: add account privacy and launch guidance"
  ```

## Open Questions and Assumptions

- **Operator-supplied launch inputs:** production SMTP credentials/provider, public base URL, privacy/deletion contact, hosting/email-provider display names, and final approved legal wording are not present in the repository. Local implementation and fake/log-email tests can proceed; public launch remains blocked until they are supplied.
- **Legal scope:** the Privacy/Terms pages implement a general public-site baseline, not jurisdiction-specific certification or legal advice.
- **Third-party fonts:** the existing Google Fonts request remains in place and must be disclosed. Self-hosting/removing fonts is outside this plan.
- **Deployment topology:** the actual reverse proxy/platform is unknown, so this plan specifies required HTTPS/rate-limit behavior and verification rather than inventing proxy configuration.
- **Legacy email collisions:** V6 intentionally fails rather than merging accounts if normalized legacy emails collide. The README preflight query and staging migration must be completed before production rollout.
- **Email delivery consistency:** delivery is synchronous after commit without a queue/outbox. Failures are recoverable through resend and produce the same generic public response; a durable email queue is a future reliability improvement, not part of this release.
