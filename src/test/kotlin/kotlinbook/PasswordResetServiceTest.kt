package kotlinbook

import kotlinbook.account.AccountService
import kotlinbook.account.hashAccountToken
import kotlinbook.account.hashVerificationToken
import kotlinbook.db.findPasswordResetTokenByHash
import kotlinbook.db.findUserByEmail
import kotlinbook.db.mapFromRow
import kotlinbook.domain.EmailVerificationToken
import kotlinbook.domain.PasswordResetToken
import kotlinbook.util.FakeEmailSender
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotliquery.queryOf
import kotliquery.sessionOf
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val FixedResetInstant = Instant.parse("2026-12-03T12:00:00Z")

class PasswordResetServiceTest {
    private val emailSender = FakeEmailSender()
    private val clock = MutableResetClock(FixedResetInstant)

    @AfterTest
    fun deleteTestAccounts() {
        emailSender.clear()
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf(
                    "DELETE FROM user_t WHERE email LIKE ?",
                    "%@password-reset.test"
                )
            )
        }
    }

    @Test
    fun verifiedRequestStoresOnlyHashedOneHourToken() {
        val service = accountService()
        val email = uniqueEmail("verified")
        val password = "original-secret-password"
        seedUser(email, password, verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC))
        val userId = assertNotNull(findUser(email)).id!!

        requestReset(service, "  ${email.uppercase()}  ")

        val message = emailSender.messages.single()
        assertEquals(email, message.to)
        assertEquals("Reset your password", message.subject)
        val rawToken = assertNotNull(
            Regex("/reset-password#token=([0-9a-f]{64})")
                .find(message.text)
        ).groupValues[1]
        assertTrue(message.text.contains("1 hour"))
        assertFalse(message.text.contains(password))
        assertFalse(message.text.contains(hashAccountToken(rawToken)))
        assertFalse(message.text.contains("$2a$"))

        val token = tokenRows(userId).single()
        val rawTokenHash = hashAccountToken(rawToken)
        assertEquals(rawTokenHash, token.tokenHash)
        assertNotEquals(rawToken, token.tokenHash)
        assertEquals(FixedResetInstant, token.createdAt.toInstant())
        assertEquals(
            token.createdAt.toInstant().plus(Duration.ofHours(1)),
            token.expiresAt.toInstant()
        )
        assertTrue(
            sessionOf(testDataSource).use { dbSess ->
                findPasswordResetTokenByHash(dbSess, rawTokenHash) != null
            }
        )
        assertTrue(verificationTokenRows(userId).isEmpty())
    }

    @Test
    fun unknownAddressDoesNothing() {
        val service = accountService()
        val email = uniqueEmail("unknown")

        requestReset(service, email)

        assertNull(findUser(email))
        assertTrue(emailSender.messages.isEmpty())
        val resetTokenCount = sessionOf(testDataSource).use { dbSess ->
            dbSess.single(
                queryOf("SELECT COUNT(*) AS cnt FROM password_reset_token_t")
            ) { it.long("cnt") }!!
        }
        assertEquals(0L, resetTokenCount)
    }

    @Test
    fun unverifiedAddressReceivesVerificationInsteadOfReset() {
        val service = accountService()
        val email = uniqueEmail("unverified")
        seedUser(email, "original-secret-password", verifiedAt = null)
        val userId = assertNotNull(findUser(email)).id!!

        requestReset(service, email)

        val message = emailSender.messages.single()
        assertEquals(email, message.to)
        assertEquals("Verify your account", message.subject)
        val rawToken = assertNotNull(
            Regex("/verify-email#token=([0-9a-f]{64})")
                .find(message.text)
        ).groupValues[1]
        assertTrue(tokenRows(userId).isEmpty())
        val verificationToken = verificationTokenRows(userId).single()
        assertEquals(hashVerificationToken(rawToken), verificationToken.tokenHash)
        assertFalse(message.text.contains("original-secret-password"))
        assertFalse(message.text.contains(hashAccountToken(rawToken)))
    }

    @Test
    fun resetRequestWithinSixtySecondsSendsNothing() {
        val service = accountService()
        val email = uniqueEmail("cooldown")
        seedUser(email, "original-secret-password", verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC))
        val userId = assertNotNull(findUser(email)).id!!

        requestReset(service, email)
        val firstToken = tokenRows(userId).single()
        val firstRawToken = emailSender.rawTokens().single()

        clock.advanceBy(Duration.ofSeconds(59))
        requestReset(service, email)

        assertEquals(1, emailSender.messages.size)
        assertEquals(
            hashAccountToken(firstRawToken),
            tokenRows(userId).single().tokenHash
        )
        assertEquals(firstToken.id, tokenRows(userId).single().id)

        clock.advanceBy(Duration.ofSeconds(1))
        requestReset(service, email)

        assertEquals(2, emailSender.messages.size)
        val rows = tokenRows(userId)
        assertEquals(2, rows.size)
        val earlier = rows.single { it.id == firstToken.id }
        assertEquals(firstToken.tokenHash, earlier.tokenHash)
        assertEquals(firstToken.createdAt.toInstant(), earlier.createdAt.toInstant())
        assertEquals(firstToken.expiresAt.toInstant(), earlier.expiresAt.toInstant())
    }

    @Test
    fun resetDeliveryFailurePersistsTokenAndEarlierLinks() {
        val service = accountService()
        val email = uniqueEmail("delivery-failure")
        seedUser(email, "original-secret-password", verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC))
        val userId = assertNotNull(findUser(email)).id!!

        requestReset(service, email)
        val firstToken = tokenRows(userId).single()
        val firstRawToken = emailSender.rawTokens().single()

        clock.advanceBy(Duration.ofSeconds(60))
        emailSender.failure = RuntimeException("smtp exploded")
        requestReset(service, email)

        assertEquals(2, emailSender.messages.size)
        val rawTokens = emailSender.rawTokens()
        assertEquals(2, rawTokens.size)
        val rows = tokenRows(userId)
        assertEquals(2, rows.size)
        val earlier = rows.single { it.id == firstToken.id }
        assertEquals(firstToken.tokenHash, earlier.tokenHash)
        assertEquals(firstToken.createdAt.toInstant(), earlier.createdAt.toInstant())
        assertEquals(firstToken.expiresAt.toInstant(), earlier.expiresAt.toInstant())
        val newToken = rows.single { it.id != firstToken.id }
        assertEquals(hashAccountToken(rawTokens.last()), newToken.tokenHash)
        assertTrue(newToken.expiresAt.toInstant().isAfter(FixedResetInstant.plusSeconds(60)))
        assertEquals(hashAccountToken(firstRawToken), earlier.tokenHash)

        emailSender.failure = null
        sessionOf(testDataSource).use { dbSess ->
            assertNotNull(findPasswordResetTokenByHash(dbSess, earlier.tokenHash))
            assertNotNull(findPasswordResetTokenByHash(dbSess, newToken.tokenHash))
        }
    }

    private fun accountService() = AccountService(
        testDataSource,
        emailSender,
        testAppConfig,
        clock
    )

    private fun requestReset(service: AccountService, email: String) {
        runBlocking { service.requestPasswordReset(email) }
    }

    private fun findUser(email: String) =
        sessionOf(testDataSource).use { findUserByEmail(it, email) }

    private fun seedUser(
        email: String,
        password: String,
        verifiedAt: ZonedDateTime?
    ): Long =
        sessionOf(testDataSource, returnGeneratedKey = true).use { dbSess ->
            createUser(
                dbSess,
                email = email,
                name = null,
                passwordText = password,
                tosAccepted = true,
                emailVerifiedAt = verifiedAt,
                tosVersion = testAppConfig.termsVersion,
                tosAcceptedAt = verifiedAt ?: FixedResetInstant.atZone(ZoneOffset.UTC)
            )
        }

    private fun tokenRows(userId: Long): List<PasswordResetToken> =
        sessionOf(testDataSource).use { dbSess ->
            dbSess.list(
                queryOf(
                    "SELECT * FROM password_reset_token_t WHERE user_id = ?",
                    userId
                ),
                ::mapFromRow
            )
        }.map(PasswordResetToken::fromRow)

    private fun verificationTokenRows(userId: Long): List<EmailVerificationToken> =
        sessionOf(testDataSource).use { dbSess ->
            dbSess.list(
                queryOf(
                    "SELECT * FROM email_verification_token_t WHERE user_id = ?",
                    userId
                ),
                ::mapFromRow
            )
        }.map(EmailVerificationToken::fromRow)

    private fun uniqueEmail(label: String) =
        "$label-${UUID.randomUUID()}@password-reset.test"
}

private class MutableResetClock(private var currentInstant: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant = currentInstant

    fun advanceBy(duration: Duration) {
        currentInstant = currentInstant.plus(duration)
    }
}
