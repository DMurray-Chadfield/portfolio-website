# Password Visibility and Password Reset Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an accessible show/hide-password control to signup and a secure, self-service email password-reset flow.

**Architecture:** Reuse the existing React account-page patterns, Ktor routes, `AccountService`, SMTP sender, BCrypt hashing, and SHA-256 token design. Add a separate password-reset token table and versioned account sessions so a successful reset invalidates existing logins on every device.

**Tech Stack:** Kotlin, Ktor, Kotliquery, Flyway, PostgreSQL/H2, BCrypt, Jakarta Mail, React 18, React Router, Vitest, Testing Library.

**Spec:** Design approved in this conversation on 2026-12-21; no separate design file was created.

## Global Constraints

- Add no new production dependencies.
- Passwords must satisfy the existing **8–72 UTF-8 byte** validation rule and use BCrypt cost 10.
- Reset tokens contain 32 random bytes encoded as 64 lowercase hexadecimal characters.
- Store only SHA-256 token hashes; raw tokens appear only in email URL fragments and reset requests.
- Reset links expire after **1 hour** and become single-use after a successful reset.
- Reset emails have a **60-second per-account cooldown**.
- Keep earlier unexpired reset links valid when another email is requested; a successful reset deletes all of them.
- Password-reset requests for unknown, verified, and unverified addresses return the same public response.
- Verified users receive reset instructions; unverified users receive verification instructions through the existing resend flow.
- A successful reset signs out existing account sessions and does not automatically log the user in.
- Follow the project's no-comments convention and existing test-first patterns.

## Review Focus

1. **Account enumeration:** absent, verified, and unverified addresses must receive identical HTTP responses — covered by `forgotPasswordResponsesDoNotRevealAccountState` in Task 4.
2. **Concurrent token use:** two submissions of one reset token must not both succeed — covered by `concurrentPasswordResetSucceedsOnce` in Task 5.
3. **Email failure:** an SMTP failure must not destroy the persisted token or invalidate earlier usable links — covered by `resetDeliveryFailurePersistsTokenAndEarlierLinks` in Task 4.
4. **Stale sessions:** cookies issued before a reset must stop working afterward — covered by `passwordResetInvalidatesExistingSessions` in Task 5.
5. **Token exposure:** reset tokens must disappear from the address bar immediately and must not be stored in plaintext — covered by `clearsFragmentImmediatelyAndSubmitsOnceInStrictMode` in Task 7 and `verifiedRequestStoresOnlyHashedOneHourToken` in Task 4.

---

### Task 1: Reusable Password Visibility Field

**Files:**
- Create: `frontend/src/components/PasswordField.jsx`
- Create: `frontend/src/components/PasswordField.test.jsx`
- Modify: `frontend/src/pages/SignupPage.jsx`
- Modify: `frontend/src/pages/SignupPage.test.jsx`
- Modify: `frontend/src/index.css`

**Interfaces:**
- Produces:
  ```jsx
  PasswordField({
    id = "password",
    label = "Password",
    value,
    onChange,
    autoComplete,
    required = true
  })
  ```
- The toggle is `type="button"`, uses `aria-controls={id}` and `aria-pressed`, and has the accessible name **Show password** or **Hide password**.

- [ ] **Step 1: Write failing component and signup tests**

  Add tests proving:
  - The input initially has `type="password"`.
  - Clicking **Show password** changes it to `type="text"` without changing its value.
  - Clicking **Hide password** restores masking.
  - `aria-pressed` reflects visibility.
  - Input changes still call `onChange`.
  - Signup retains `autoComplete="new-password"` and submits the same password after toggling.

- [ ] **Step 2: Run the tests and confirm failure**

  ```bash
  cd frontend && npx vitest run src/components/PasswordField.test.jsx src/pages/SignupPage.test.jsx
  ```

  Expected: failure because `PasswordField` does not exist.

- [ ] **Step 3: Implement and integrate `PasswordField`**

  Replace only Signup's password label/input with the new component. Keep password state in `SignupPage`; visibility state belongs inside `PasswordField`, and masking resets when the component unmounts after successful signup.

  Add wrapper/toggle CSS without affecting normal submit-button styling. Ensure keyboard focus, mobile layout, and visible focus indicators remain usable.

- [ ] **Step 4: Run the focused tests**

  ```bash
  cd frontend && npx vitest run src/components/PasswordField.test.jsx src/pages/SignupPage.test.jsx
  ```

  Expected: PASS.

- [ ] **Step 5: Commit**

  ```bash
  git add frontend/src/components/PasswordField.jsx frontend/src/components/PasswordField.test.jsx frontend/src/pages/SignupPage.jsx frontend/src/pages/SignupPage.test.jsx frontend/src/index.css
  git commit -m "feat: add signup password visibility toggle"
  ```

---

### Task 2: Reset Token and Session-Version Persistence

**Files:**
- Create: `src/main/resources/db/migration/common/V7__add_password_reset.sql`
- Create: `src/test/kotlin/kotlinbook/PasswordResetRepositoryTest.kt`
- Modify: `src/main/kotlin/kotlinbook/domain/Account.kt`
- Modify: `src/main/kotlin/kotlinbook/domain/User.kt`
- Modify: `src/main/kotlin/kotlinbook/account/VerificationTokens.kt`
- Modify: `src/main/kotlin/kotlinbook/db/AccountRepository.kt`

**Interfaces:**
- Add `PasswordResetToken` with `id`, `userId`, `tokenHash`, `createdAt`, and `expiresAt`.
- Add `User.sessionVersion: Long`.
- Add:
  ```kotlin
  fun hashAccountToken(rawToken: String): String
  ```
  Keep `hashVerificationToken` delegating to it for compatibility.
- Add repository functions:
  ```kotlin
  insertPasswordResetToken(...): Long
  latestPasswordResetTokenCreatedAt(...): ZonedDateTime?
  findPasswordResetTokenByHash(...): PasswordResetToken?
  deleteExpiredPasswordResetTokens(...): Int
  deletePasswordResetTokensForUser(...): Int
  updatePasswordAndIncrementSessionVersion(
      dbSess: Session,
      userId: Long,
      passwordHash: ByteArray,
      updatedAt: ZonedDateTime
  ): Int
  ```

- [ ] **Step 1: Write failing repository tests**

  Add:
  - `passwordResetTokenRoundTrip`: inserted hash, timestamps, and user ID can be retrieved by hash.
  - `latestResetTokenAndExpiryCleanupSelectExpectedRows`: latest timestamp is correct and expired rows are removed at the expiry boundary.
  - `deleteResetTokensForUserLeavesOtherUsersTokens`: only the target user's tokens are deleted.
  - `passwordUpdateChangesHashTimestampAndSessionVersion`: the update increments `session_version` exactly once and writes `updated_at`.
  - `newUserStartsAtSessionVersionZero`: the migration default is used.

- [ ] **Step 2: Run tests and confirm failure**

  ```bash
  ./gradlew test --tests "kotlinbook.PasswordResetRepositoryTest"
  ```

  Expected: failure because the schema and repository API do not exist.

- [ ] **Step 3: Add V7 and persistence code**

  V7 must:
  - Add `user_t.session_version BIGINT NOT NULL DEFAULT 0`.
  - Create `password_reset_token_t` with a cascading user foreign key, unique `CHAR(64)` token hash, creation timestamp, and expiration timestamp.
  - Index `password_reset_token_t(user_id)`.

  Token lookup by hash must use `FOR UPDATE` for transactional single-use consumption. The password update must increment `session_version` in SQL rather than reading and rewriting it.

- [ ] **Step 4: Run repository and existing account tests**

  ```bash
  ./gradlew test --tests "kotlinbook.PasswordResetRepositoryTest" --tests "kotlinbook.UserTest"
  ```

  Expected: PASS.

- [ ] **Step 5: Commit**

  ```bash
  git add src/main/resources/db/migration/common/V7__add_password_reset.sql src/main/kotlin/kotlinbook/domain/Account.kt src/main/kotlin/kotlinbook/domain/User.kt src/main/kotlin/kotlinbook/account/VerificationTokens.kt src/main/kotlin/kotlinbook/db/AccountRepository.kt src/test/kotlin/kotlinbook/PasswordResetRepositoryTest.kt src/test/kotlin/kotlinbook/UserTest.kt
  git commit -m "feat: add password reset persistence"
  ```

---

### Task 3: Versioned Account Sessions

**Files:**
- Modify: `src/main/kotlin/kotlinbook/Auth.kt`
- Modify: `src/main/kotlin/kotlinbook/Ktor.kt`
- Modify: `src/main/kotlin/kotlinbook/web/KitchenAccess.kt`
- Modify: `src/main/kotlin/kotlinbook/WebappSecurityConfig.kt`
- Modify: `src/test/kotlin/kotlinbook/UserTest.kt`
- Modify: `src/test/kotlin/kotlinbook/AccountServiceTest.kt`
- Create: `src/test/kotlin/kotlinbook/SessionVersionTest.kt`

**Interfaces:**
- Change:
  ```kotlin
  data class Success(
      val userId: Long,
      val sessionVersion: Long
  ) : AuthenticationResult()
  ```
- Change:
  ```kotlin
  data class UserSession(
      val userId: Long,
      val sessionVersion: Long = 0
  ) : Principal
  ```
- Add:
  ```kotlin
  fun isValidUserSession(session: UserSession, user: User?): Boolean
  ```

- [ ] **Step 1: Write failing session tests**

  Add:
  - `sessionVersionMismatchRejectsMeAndClearsCookie`.
  - `sessionVersionMismatchRejectsKitchenReadAndWriteRoutes`.
  - `sessionVersionMismatchRejectsLegacySecret`.
  - `matchingSessionVersionRemainsAuthenticated`.
  - `rememberMeValidationPasswordChangesWhenAccountPasswordChanges`.

  Update existing `AuthenticationResult.Success(userId)` assertions to include the expected version.

- [ ] **Step 2: Run tests and confirm failure**

  ```bash
  ./gradlew test --tests "kotlinbook.SessionVersionTest" --tests "kotlinbook.UserTest"
  ```

  Expected: failure because session versions are not carried or checked.

- [ ] **Step 3: Implement version propagation and validation**

  - Populate `Success.sessionVersion` during authentication.
  - Store it in both API and legacy login cookies.
  - Require an existing, verified user whose current `sessionVersion` equals the cookie's version.
  - Apply that check in `/api/me`, both Kitchen wrappers, Ktor's `auth-session` validator, and `/secret`.
  - Clear rejected Ktor cookies where the existing code already does so.
  - Make Spring remember-me validation derive its signing password from the user's current BCrypt hash rather than the constant `"{noop}"`, so changing the password invalidates old remember-me cookies.

- [ ] **Step 4: Run session and account regression tests**

  ```bash
  ./gradlew test --tests "kotlinbook.SessionVersionTest" --tests "kotlinbook.AccountApiTest" --tests "kotlinbook.KitchenApiTest" --tests "kotlinbook.UserTest" --tests "kotlinbook.AccountServiceTest"
  ```

  Expected: PASS.

- [ ] **Step 5: Commit**

  ```bash
  git add src/main/kotlin/kotlinbook/Auth.kt src/main/kotlin/kotlinbook/Ktor.kt src/main/kotlin/kotlinbook/web/KitchenAccess.kt src/main/kotlin/kotlinbook/WebappSecurityConfig.kt src/test/kotlin/kotlinbook/UserTest.kt src/test/kotlin/kotlinbook/AccountServiceTest.kt src/test/kotlin/kotlinbook/SessionVersionTest.kt
  git commit -m "feat: version account sessions"
  ```

---

### Task 4: Forgot-Password API and Email Delivery

**Files:**
- Modify: `src/main/kotlin/kotlinbook/account/AccountService.kt`
- Modify: `src/main/kotlin/kotlinbook/web/AccountRoutes.kt`
- Create: `src/test/kotlin/kotlinbook/PasswordResetServiceTest.kt`
- Create: `src/test/kotlin/kotlinbook/PasswordResetApiTest.kt`

**Interfaces:**
- Add:
  ```kotlin
  suspend fun AccountService.requestPasswordReset(email: String)
  ```
- Add:
  ```text
  POST /api/forgot-password
  { "email": "ada@example.com" }
  ```
- Accepted response: HTTP 202:
  ```json
  {
    "success": true,
    "message": "If the email is eligible, account instructions will be sent."
  }
  ```

- [ ] **Step 1: Write failing service and API tests**

  Add:
  - `verifiedRequestStoresOnlyHashedOneHourToken`: email contains `/reset-password#token=<64 hex>`; database contains only its SHA-256 hash and an expiry exactly one hour after creation.
  - `unknownAddressDoesNothing`.
  - `unverifiedAddressReceivesVerificationInsteadOfReset`.
  - `resetRequestWithinSixtySecondsSendsNothing`.
  - `resetDeliveryFailurePersistsTokenAndEarlierLinks`.
  - `forgotPasswordResponsesDoNotRevealAccountState`: absent, verified, and unverified responses have identical status/body.
  - `forgotPasswordRejectsMalformedWrongTypeAndBlankPayloads`: malformed/wrong-type JSON returns 400; missing or blank email returns 422; no email is sent.

- [ ] **Step 2: Run tests and confirm failure**

  ```bash
  ./gradlew test --tests "kotlinbook.PasswordResetServiceTest" --tests "kotlinbook.PasswordResetApiTest"
  ```

  Expected: failure because the service operation and endpoint do not exist.

- [ ] **Step 3: Implement reset requests**

  In one database transaction:
  - Remove expired reset tokens.
  - Apply the per-account cooldown.
  - Insert a new hashed token with a one-hour expiry.

  Send email only after commit through the existing fault-tolerant `deliverEmail`. Use subject **Reset your password**, state the one-hour expiry, and never include the password or token hash.

  Unknown addresses do nothing. Unverified addresses call the existing verification delivery path and create no reset token.

- [ ] **Step 4: Run focused backend tests**

  ```bash
  ./gradlew test --tests "kotlinbook.PasswordResetServiceTest" --tests "kotlinbook.PasswordResetApiTest" --tests "kotlinbook.AccountApiTest"
  ```

  Expected: PASS.

- [ ] **Step 5: Commit**

  ```bash
  git add src/main/kotlin/kotlinbook/account/AccountService.kt src/main/kotlin/kotlinbook/web/AccountRoutes.kt src/test/kotlin/kotlinbook/PasswordResetServiceTest.kt src/test/kotlin/kotlinbook/PasswordResetApiTest.kt
  git commit -m "feat: add forgot password requests"
  ```

---

### Task 5: Single-Use Password Reset Completion

**Files:**
- Modify: `src/main/kotlin/kotlinbook/domain/Account.kt`
- Modify: `src/main/kotlin/kotlinbook/account/AccountService.kt`
- Modify: `src/main/kotlin/kotlinbook/web/AccountRoutes.kt`
- Modify: `src/test/kotlin/kotlinbook/PasswordResetServiceTest.kt`
- Modify: `src/test/kotlin/kotlinbook/PasswordResetApiTest.kt`

**Interfaces:**
- Add:
  ```kotlin
  sealed class ResetPasswordResult {
      object Reset : ResetPasswordResult()
      object InvalidOrExpired : ResetPasswordResult()
      data class Invalid(val error: String) : ResetPasswordResult()
  }
  ```
- Add:
  ```kotlin
  suspend fun AccountService.resetPassword(
      rawToken: String,
      password: String?
  ): ResetPasswordResult
  ```
- Add:
  ```text
  POST /api/reset-password
  { "token": "<64 hex>", "password": "<new password>" }
  ```

- [ ] **Step 1: Write failing completion tests**

  Add:
  - `validResetUpdatesPasswordAndDeletesAllUserTokens`: BCrypt verifies only the new password, all reset tokens disappear, and `updated_at` and `session_version` advance.
  - `passwordResetInvalidatesExistingSessions`: a cookie issued before reset receives 401 from `/api/me` and protected Kitchen routes afterward.
  - `resetRejectsMalformedUnknownExpiredAndReusedTokensWithoutChangingPassword`.
  - `concurrentPasswordResetSucceedsOnce`: exactly one `Reset` and one `InvalidOrExpired`.
  - `resetPasswordValidationUsesUtf8Boundaries`: 7/73-byte passwords fail; 8/72-byte passwords pass without bypassing token checks.
  - API tests for 400 malformed JSON, 422 missing fields or invalid passwords, 400 invalid/expired tokens, and 200 `{"success":true}` on success.

- [ ] **Step 2: Run tests and confirm failure**

  ```bash
  ./gradlew test --tests "kotlinbook.PasswordResetServiceTest" --tests "kotlinbook.PasswordResetApiTest"
  ```

  Expected: failure because reset completion is absent.

- [ ] **Step 3: Implement transactional reset completion**

  Validate the new password with `validatePassword`. Within one transaction:
  1. Lock and retrieve the token by SHA-256 hash.
  2. Reject malformed, missing, or expired tokens.
  3. Hash the new password with BCrypt cost 10.
  4. Update password, timestamp, and session version.
  5. Delete every reset token belonging to that user.

  Return HTTP 400 with **Reset link is invalid or expired** for token failures. Clear the current browser's session cookie on success, but do not create a new session.

- [ ] **Step 4: Run reset and session tests**

  ```bash
  ./gradlew test --tests "kotlinbook.PasswordResetServiceTest" --tests "kotlinbook.PasswordResetApiTest" --tests "kotlinbook.SessionVersionTest"
  ```

  Expected: PASS.

- [ ] **Step 5: Commit**

  ```bash
  git add src/main/kotlin/kotlinbook/domain/Account.kt src/main/kotlin/kotlinbook/account/AccountService.kt src/main/kotlin/kotlinbook/web/AccountRoutes.kt src/test/kotlin/kotlinbook/PasswordResetServiceTest.kt src/test/kotlin/kotlinbook/PasswordResetApiTest.kt
  git commit -m "feat: complete single-use password resets"
  ```

---

### Task 6: Forgot-Password Frontend

**Files:**
- Create: `frontend/src/pages/ForgotPasswordPage.jsx`
- Create: `frontend/src/pages/ForgotPasswordPage.test.jsx`
- Modify: `frontend/src/lib/account/api.js`
- Modify: `frontend/src/lib/account/api.test.js`
- Modify: `frontend/src/pages/LoginPage.jsx`
- Modify: `frontend/src/pages/LoginPage.test.jsx`
- Modify: `frontend/src/App.jsx`
- Modify: `frontend/src/App.test.jsx`

**Interfaces:**
- Add:
  ```js
  requestPasswordReset(email)
  ```
  calling `POST /api/forgot-password`.
- Add public route `/forgot-password`.

- [ ] **Step 1: Write failing UI and API tests**

  Cover:
  - Login's **Forgot password?** link carries the entered email through router state.
  - The page renders the email field and accepts a prefilled value.
  - Successful submission displays the generic account-instructions message without revealing account state.
  - Server/network errors appear in an alert.
  - The submit button is disabled while pending.
  - `/forgot-password` renders before the catch-all route.
  - The API helper posts the expected JSON and credentials.

- [ ] **Step 2: Run tests and confirm failure**

  ```bash
  cd frontend && npx vitest run src/pages/ForgotPasswordPage.test.jsx src/pages/LoginPage.test.jsx src/lib/account/api.test.js src/App.test.jsx
  ```

  Expected: failure because the page, route, link, and helper are missing.

- [ ] **Step 3: Implement the forgot-password flow**

  Follow `ResendVerificationPage`'s form, pending, accepted, and authenticated-visitor patterns. Include links back to login and to resend verification.

- [ ] **Step 4: Run focused frontend tests**

  ```bash
  cd frontend && npx vitest run src/pages/ForgotPasswordPage.test.jsx src/pages/LoginPage.test.jsx src/lib/account/api.test.js src/App.test.jsx
  ```

  Expected: PASS.

- [ ] **Step 5: Commit**

  ```bash
  git add frontend/src/pages/ForgotPasswordPage.jsx frontend/src/pages/ForgotPasswordPage.test.jsx frontend/src/lib/account/api.js frontend/src/lib/account/api.test.js frontend/src/pages/LoginPage.jsx frontend/src/pages/LoginPage.test.jsx frontend/src/App.jsx frontend/src/App.test.jsx
  git commit -m "feat: add forgot password page"
  ```

---

### Task 7: Reset-Password Frontend

**Files:**
- Create: `frontend/src/pages/ResetPasswordPage.jsx`
- Create: `frontend/src/pages/ResetPasswordPage.test.jsx`
- Create: `frontend/src/lib/account/token.js`
- Modify: `frontend/src/pages/VerifyEmailPage.jsx`
- Modify: `frontend/src/lib/account/api.js`
- Modify: `frontend/src/lib/account/api.test.js`
- Modify: `frontend/src/pages/LoginPage.jsx`
- Modify: `frontend/src/pages/LoginPage.test.jsx`
- Modify: `frontend/src/App.jsx`
- Modify: `frontend/src/App.test.jsx`

**Interfaces:**
- Add:
  ```js
  resetPassword({ token, password })
  ```
- Add public route `/reset-password`.
- Move shared fragment parsing/token-pattern utilities into `token.js` without changing verification behavior.
- Login recognizes router state `passwordReset: true`.

- [ ] **Step 1: Write failing reset-page tests**

  Add:
  - `clearsFragmentImmediatelyAndSubmitsOnceInStrictMode`: hash disappears immediately, no request occurs before form submission, and exactly one reset request contains the raw token and password.
  - `missingAndMalformedTokensShowRecoveryWithoutSubmitting`.
  - `invalidOrExpiredResponseLinksBackToForgotPassword`.
  - `successfulResetReturnsToLoginWithoutAuthenticating`: client session state is refreshed/cleared and login receives `passwordReset: true`.
  - `newPasswordUsesVisibilityToggleAndNewPasswordAutocomplete`.
  - `serverAndNetworkErrorsRemainVisibleWithoutLosingEnteredPassword`.
  - `pendingSubmissionDisablesResetButton`.
  - Existing verification fragment tests still pass after utility extraction.

- [ ] **Step 2: Run tests and confirm failure**

  ```bash
  cd frontend && npx vitest run src/pages/ResetPasswordPage.test.jsx src/pages/VerifyEmailPage.test.jsx src/pages/LoginPage.test.jsx src/lib/account/api.test.js src/App.test.jsx
  ```

  Expected: failure because reset UI and helper do not exist.

- [ ] **Step 3: Implement the reset flow**

  Read and clear `#token=` in an effect using the same StrictMode-safe approach as email verification. Do not access `window` during server-side rendering.

  Show:
  - A preparing state while reading the fragment.
  - A recovery state for missing/malformed tokens.
  - A form with `PasswordField` and `autoComplete="new-password"` for usable links.
  - Invalid/expired, validation, and network errors.
  - A login notice reading **Password reset. You can now log in with your new password.** after success.

  Never automatically call the login API.

- [ ] **Step 4: Run focused frontend tests**

  ```bash
  cd frontend && npx vitest run src/pages/ResetPasswordPage.test.jsx src/pages/VerifyEmailPage.test.jsx src/pages/LoginPage.test.jsx src/lib/account/api.test.js src/App.test.jsx
  ```

  Expected: PASS.

- [ ] **Step 5: Commit**

  ```bash
  git add frontend/src/pages/ResetPasswordPage.jsx frontend/src/pages/ResetPasswordPage.test.jsx frontend/src/lib/account/token.js frontend/src/pages/VerifyEmailPage.jsx frontend/src/lib/account/api.js frontend/src/lib/account/api.test.js frontend/src/pages/LoginPage.jsx frontend/src/pages/LoginPage.test.jsx frontend/src/App.jsx frontend/src/App.test.jsx
  git commit -m "feat: add reset password page"
  ```

---

### Task 8: Documentation and End-to-End Verification

**Files:**
- Modify: `README.md`
- Modify: `frontend/src/pages/PrivacyPage.jsx`
- Modify: `frontend/src/content/legal.js`
- Modify: `frontend/src/pages/LegalPages.test.jsx`
- Include refreshed generated frontend assets if the build changes tracked files under `src/main/resources/public/`.

**Interfaces:**
- No new runtime interfaces.

- [ ] **Step 1: Update account and privacy documentation**

  Document:
  - Both new endpoints and request bodies.
  - Local testing through logged account emails.
  - One-hour token lifetime, single-use behavior, cooldown, and session revocation.
  - Edge limits of **5 forgot-password requests/15 minutes/IP** and **20 reset attempts/15 minutes/IP**.
  - Reset-token cascade behavior in the manual account-deletion runbook.
  - Privacy storage/deletion of hashed reset tokens and password-reset use of email.
  - Privacy effective date `2026-12-21`.

- [ ] **Step 2: Run frontend verification**

  ```bash
  cd frontend && npm test
  ```

  ```bash
  cd frontend && npm run lint
  ```

  ```bash
  cd frontend && npm run build
  ```

  Expected: all tests pass, lint reports no errors, and the production build succeeds.

- [ ] **Step 3: Run the complete backend suite**

  ```bash
  ./gradlew test
  ```

  Expected: all Kotlin and frontend-integrated build steps pass.

- [ ] **Step 4: Perform a local smoke test**

  Using the local log email sender:
  1. Toggle signup password visibility in both directions and create/verify an account.
  2. Open two authenticated browser sessions.
  3. Request a reset from login and open the logged reset link.
  4. Confirm the fragment disappears immediately.
  5. Reset the password and verify that no automatic login occurs.
  6. Confirm both old sessions are rejected.
  7. Confirm the old password fails and the new password succeeds.
  8. Confirm reusing the reset link fails.

- [ ] **Step 5: Commit documentation and generated assets**

  ```bash
  git add README.md frontend/src/pages/PrivacyPage.jsx frontend/src/content/legal.js frontend/src/pages/LegalPages.test.jsx src/main/resources/public
  git commit -m "docs: document password recovery"
  ```
