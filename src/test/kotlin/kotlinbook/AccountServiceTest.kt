package kotlinbook

import kotlinbook.account.AccountService
import kotlinbook.account.hashVerificationToken
import kotlinbook.db.findUserByEmail
import kotlinbook.db.mapFromRow
import kotlinbook.domain.EmailVerificationToken
import kotlinbook.domain.SignupInput
import kotlinbook.domain.SignupResult
import kotlinbook.util.FakeEmailSender
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotlinbook.web.validation.validatePassword
import kotliquery.queryOf
import kotliquery.sessionOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val FixedInstant = Instant.parse("2026-12-03T12:00:00Z")

class AccountServiceTest {
    private val emailSender = FakeEmailSender()
    private val clock = MutableClock(FixedInstant)

    @AfterTest
    fun deleteTestAccounts() {
        emailSender.clear()
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf("DELETE FROM user_t WHERE email LIKE ?", "%@signup.test")
            )
        }
    }

    @Test
    fun newSignupPersistsUnverifiedUserAndTermsMetadata() {
        val service = accountService()
        val rawEmail = "  New-Signup-${UUID.randomUUID()}@Signup.TEST "

        assertEquals(
            SignupResult.Accepted,
            signup(service, rawEmail, "correct horse battery", name = "Alice")
        )

        val normalized = normalizeAccountEmail(rawEmail)
        val user = assertNotNull(findUser(normalized))
        assertEquals(normalized, user.email)
        assertEquals("Alice", user.name)
        assertNull(user.emailVerifiedAt)
        assertEquals(true, user.tosAccepted)
        assertEquals("2026-12-03", user.tosVersion)
        assertEquals(FixedInstant, user.tosAcceptedAt?.toInstant())

        val hash = assertNotNull(user.passwordHash).array()
        assertTrue(
            bcryptVerifier.verify(
                "correct horse battery".toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )

        val namelessEmail = uniqueEmail("nameless")
        assertEquals(
            SignupResult.Accepted,
            signup(service, namelessEmail, "another password", name = "   ")
        )
        assertNull(assertNotNull(findUser(namelessEmail)).name)
    }

    @Test
    fun newSignupSendsOnlyVerificationEmail() {
        val service = accountService()
        val password = "correct horse battery"
        val rawEmail = "  Verify-Me-${UUID.randomUUID()}@Signup.TEST "

        assertEquals(
            SignupResult.Accepted,
            signup(service, rawEmail, password)
        )

        val message = emailSender.messages.single()
        assertEquals(normalizeAccountEmail(rawEmail), message.to)
        assertEquals("Verify your account", message.subject)
        assertTrue(
            Regex("/verify-email#token=[0-9a-f]{64}").containsMatchIn(
                message.text
            )
        )
        assertTrue(message.text.contains("24 hours"))
        assertFalse(message.text.contains(password))
        assertFalse(message.text.contains("\$2a\$"))
        assertFalse(
            message.text.contains(
                hashVerificationToken(emailSender.rawTokens().single())
            )
        )
    }

    @Test
    fun signupStoresOnlySha256TokenHash() {
        val service = accountService()
        val email = uniqueEmail("token-hash")

        assertEquals(
            SignupResult.Accepted,
            signup(service, email, "correct horse battery")
        )

        val rawToken = emailSender.rawTokens().single()
        val user = assertNotNull(findUser(email))
        val token = tokenRows(assertNotNull(user.id)).single()

        assertEquals(hashVerificationToken(rawToken), token.tokenHash)
        assertNotEquals(rawToken, token.tokenHash)
        assertEquals(FixedInstant, token.createdAt.toInstant())
        assertEquals(
            token.createdAt.toInstant().plus(24, ChronoUnit.HOURS),
            token.expiresAt.toInstant()
        )
    }

    @Test
    fun duplicateVerifiedSignupDoesNotChangeCredentials() {
        val service = accountService()
        val email = uniqueEmail("dup-verified")
        val verifiedAt = ZonedDateTime.parse("2026-01-02T03:04:05Z")
        val acceptedAt = ZonedDateTime.parse("2026-01-02T03:04:06Z")
        seedUser(
            email = email,
            name = "Original Name",
            password = "original-password",
            emailVerifiedAt = verifiedAt,
            tosVersion = "2026-01-01",
            tosAcceptedAt = acceptedAt
        )
        val originalHash =
            assertNotNull(findUser(email)).let { assertNotNull(it.passwordHash) }
                .array()
                .copyOf()

        assertEquals(
            SignupResult.Accepted,
            signup(
                service,
                "  ${email.uppercase()}  ",
                "attacker-password",
                name = "Attacker"
            )
        )

        val user = assertNotNull(findUser(email))
        assertEquals("Original Name", user.name)
        assertEquals("2026-01-01", user.tosVersion)
        assertEquals(acceptedAt.toInstant(), user.tosAcceptedAt?.toInstant())
        assertEquals(verifiedAt.toInstant(), user.emailVerifiedAt?.toInstant())
        val hash = assertNotNull(user.passwordHash).array()
        assertTrue(originalHash.contentEquals(hash))
        assertTrue(
            bcryptVerifier.verify(
                "original-password".toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )
        assertTrue(
            !bcryptVerifier.verify(
                "attacker-password".toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )

        val message = emailSender.messages.single()
        assertEquals(email, message.to)
        assertEquals("Account already registered", message.subject)
        assertTrue(message.text.contains("${testAppConfig.publicBaseUrl}/login"))
        assertFalse(message.text.contains("original-password"))
        assertFalse(message.text.contains("attacker-password"))

        assertTrue(tokenRows(assertNotNull(user.id)).isEmpty())
    }

    @Test
    fun duplicateUnverifiedSignupDoesNotChangeCredentials() {
        val service = accountService()
        val email = uniqueEmail("dup-unverified")

        assertEquals(
            SignupResult.Accepted,
            signup(service, email, "first-password", name = "First")
        )
        val userId = assertNotNull(assertNotNull(findUser(email)).id)
        val originalHash =
            assertNotNull(findUser(email)).let { assertNotNull(it.passwordHash) }
                .array()
                .copyOf()
        val firstToken = tokenRows(userId).single()

        assertEquals(
            SignupResult.Accepted,
            signup(service, email.uppercase(), "second-password", name = "Second")
        )
        assertEquals(1, emailSender.messages.size)
        assertEquals(1, tokenRows(userId).size)

        clock.advanceBy(Duration.ofSeconds(61))
        assertEquals(
            SignupResult.Accepted,
            signup(service, "  $email  ", "third-password", name = "Third")
        )

        assertEquals(2, emailSender.messages.size)
        emailSender.messages.forEach {
            assertEquals("Verify your account", it.subject)
            assertEquals(email, it.to)
        }

        val tokens = tokenRows(userId)
        assertEquals(2, tokens.size)
        assertEquals(
            firstToken.tokenHash,
            tokens.single { it.id == firstToken.id }.tokenHash
        )
        val newToken = tokens.single { it.id != firstToken.id }
        assertEquals(
            FixedInstant.plusSeconds(61),
            newToken.createdAt.toInstant()
        )

        val unchanged = assertNotNull(findUser(email))
        assertEquals("First", unchanged.name)
        val hash = assertNotNull(unchanged.passwordHash).array()
        assertTrue(originalHash.contentEquals(hash))
        assertTrue(
            bcryptVerifier.verify(
                "first-password".toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )
        assertTrue(
            !bcryptVerifier.verify(
                "second-password".toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )
        assertEquals("2026-12-03", unchanged.tosVersion)
        assertEquals(FixedInstant, unchanged.tosAcceptedAt?.toInstant())
        assertNull(unchanged.emailVerifiedAt)
    }

    @Test
    fun signupDeliveryFailurePersistsResolvableAccount() {
        val service = accountService()
        val email = uniqueEmail("delivery-failure")
        emailSender.failure = RuntimeException("smtp exploded")

        assertEquals(
            SignupResult.Accepted,
            signup(service, email, "correct horse battery")
        )

        val user = assertNotNull(findUser(email))
        assertNull(user.emailVerifiedAt)
        val rawToken = emailSender.rawTokens().single()
        val token = tokenRows(assertNotNull(user.id)).single()
        assertEquals(hashVerificationToken(rawToken), token.tokenHash)
    }

    @Test
    fun seventyTwoByteSignupPasswordPersistsAndAuthenticates() {
        val service = accountService()
        val email = uniqueEmail("pw-72")
        val password = "\u3042".repeat(24)
        assertEquals(72, password.toByteArray(Charsets.UTF_8).size)

        assertEquals(SignupResult.Accepted, signup(service, email, password))

        val userId = assertNotNull(assertNotNull(findUser(email)).id)
        val hash = assertNotNull(findUser(email)).let {
            assertNotNull(it.passwordHash)
        }.array()
        assertTrue(
            bcryptVerifier.verify(
                password.toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )

        markEmailVerified(userId)
        assertEquals(
            AuthenticationResult.Success(userId),
            sessionOf(testDataSource).use {
                authenticateUser(it, email, password)
            }
        )
    }

    @Test
    fun seventyThreeBytePasswordIsRejectedWithoutInsert() {
        val service = accountService()
        val email = uniqueEmail("pw-73")
        val password = "a".repeat(73)
        assertEquals(73, password.toByteArray(Charsets.UTF_8).size)

        assertTrue(
            validatePassword(password).fold({ it.error.isNotBlank() }, { false })
        )
        assertIs<SignupResult.Invalid>(signup(service, email, password))
        assertNull(findUser(email))
    }

    @Test
    fun concurrentSignupCreatesOneAccount() {
        val calls = AtomicInteger(0)
        val barrier = CyclicBarrier(2)
        val service = accountService(
            tokenGenerator = {
                val call = calls.getAndIncrement()
                if (call < 2) {
                    barrier.await(10, TimeUnit.SECONDS)
                }
                "race-token-$call"
            }
        )
        val email = uniqueEmail("race")

        val results = runBlocking {
            listOf(
                async(Dispatchers.IO) {
                    service.signup(
                        SignupInput(
                            email = "  ${email.uppercase()}  ",
                            password = "correct horse battery",
                            name = null,
                            tosAccepted = true
                        )
                    )
                },
                async(Dispatchers.IO) {
                    service.signup(
                        SignupInput(
                            email = email,
                            password = "correct horse battery",
                            name = null,
                            tosAccepted = true
                        )
                    )
                }
            ).awaitAll()
        }

        assertEquals(SignupResult.Accepted, results[0])
        assertEquals(SignupResult.Accepted, results[1])

        val userCount = sessionOf(testDataSource).use { dbSess ->
            dbSess.single(
                queryOf(
                    "SELECT COUNT(*) AS cnt FROM user_t WHERE email = ?",
                    email
                )
            ) { it.int("cnt") }!!
        }
        assertEquals(1, userCount)

        val user = assertNotNull(findUser(email))
        assertEquals(1, tokenRows(assertNotNull(user.id)).size)
        assertEquals(1, emailSender.messages.size)
        assertEquals("Verify your account", emailSender.messages.single().subject)
        assertEquals(email, emailSender.messages.single().to)
    }

    private fun accountService(
        tokenGenerator: () -> String = { getRandomBytesHex(32) }
    ) = AccountService(
        testDataSource,
        emailSender,
        testAppConfig,
        clock,
        tokenGenerator
    )

    private fun uniqueEmail(label: String) =
        "$label-${UUID.randomUUID()}@signup.test"

    private fun signup(
        service: AccountService,
        email: String?,
        password: String?,
        name: String? = null,
        tosAccepted: Boolean? = true
    ): SignupResult {
        return runBlocking {
            service.signup(
                SignupInput(
                    email = email,
                    password = password,
                    name = name,
                    tosAccepted = tosAccepted
                )
            )
        }
    }

    private fun findUser(email: String) = sessionOf(testDataSource).use {
        findUserByEmail(it, email)
    }

    private fun tokenRows(userId: Long): List<EmailVerificationToken> =
        sessionOf(testDataSource).use { dbSess ->
            dbSess.list(
                queryOf(
                    "SELECT * FROM email_verification_token_t WHERE user_id = ?",
                    userId
                ),
                ::mapFromRow
            )
        }.map(EmailVerificationToken::fromRow)

    private fun seedUser(
        email: String,
        name: String,
        password: String,
        emailVerifiedAt: ZonedDateTime?,
        tosVersion: String?,
        tosAcceptedAt: ZonedDateTime?
    ): Long =
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            createUser(
                dbSess,
                email = email,
                name = name,
                passwordText = password,
                tosAccepted = true,
                emailVerifiedAt = emailVerifiedAt,
                tosVersion = tosVersion,
                tosAcceptedAt = tosAcceptedAt
            )
        }

    private fun markEmailVerified(userId: Long) {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf(
                    "UPDATE user_t SET email_verified_at = ? WHERE id = ?",
                    ZonedDateTime.now(clock),
                    userId
                )
            )
        }
    }
}

private class MutableClock(private var currentInstant: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = currentInstant

    fun advanceBy(duration: Duration) {
        currentInstant = currentInstant.plus(duration)
    }
}
