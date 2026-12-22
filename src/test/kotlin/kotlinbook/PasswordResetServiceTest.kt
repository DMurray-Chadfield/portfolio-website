package kotlinbook

import kotlinbook.account.AccountService
import kotlinbook.account.hashAccountToken
import kotlinbook.account.hashVerificationToken
import kotlinbook.db.findPasswordResetTokenByHash
import kotlinbook.db.findUserByEmail
import kotlinbook.db.mapFromRow
import kotlinbook.domain.EmailVerificationToken
import kotlinbook.domain.PasswordResetToken
import kotlinbook.domain.ResetPasswordResult
import kotlinbook.util.FakeEmailSender
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotliquery.queryOf
import kotliquery.sessionOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.sql.Timestamp
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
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

    @Test
    fun validResetUpdatesPasswordAndDeletesAllUserTokens() {
        val service = accountService()
        val email = uniqueEmail("complete")
        val oldPassword = "original-secret-password"
        val newPassword = "replacement-secret-password"
        seedUser(
            email,
            oldPassword,
            verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC)
        )
        val userId = assertNotNull(findUser(email)).id!!
        setUpdatedAt(userId, FixedResetInstant.minusSeconds(3600))
        val before = assertNotNull(findUser(email))

        requestReset(service, email)
        clock.advanceBy(Duration.ofSeconds(60))
        requestReset(service, email)
        assertEquals(2, tokenRows(userId).size)
        val rawToken = emailSender.rawTokens().first()

        assertEquals(
            ResetPasswordResult.Reset,
            reset(service, rawToken, newPassword)
        )

        val after = assertNotNull(findUser(email))
        val storedHash = assertNotNull(after.passwordHash).array().copyOf()
        assertTrue(
            bcryptVerifier.verify(
                newPassword.toByteArray(Charsets.UTF_8),
                storedHash
            ).verified
        )
        assertFalse(
            bcryptVerifier.verify(
                oldPassword.toByteArray(Charsets.UTF_8),
                storedHash
            ).verified
        )
        assertTrue(tokenRows(userId).isEmpty())
        assertEquals(
            FixedResetInstant.plusSeconds(60),
            after.updatedAt?.toInstant()
        )
        assertEquals(before.sessionVersion, 0L)
        assertEquals(1L, after.sessionVersion)
    }

    @Test
    fun resetRejectsMalformedUnknownExpiredAndReusedTokensWithoutChangingPassword() {
        val service = accountService()
        val email = uniqueEmail("reject")
        val oldPassword = "original-secret-password"
        val newPassword = "replacement-secret-password"
        seedUser(
            email,
            oldPassword,
            verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC)
        )
        val userId = assertNotNull(findUser(email)).id!!
        val initial = assertNotNull(findUser(email))
        val initialHash =
            assertNotNull(initial.passwordHash).array().copyOf()

        fun assertUnchanged() {
            val user = assertNotNull(findUser(email))
            val storedHash =
                assertNotNull(user.passwordHash).array().copyOf()
            assertTrue(initialHash.contentEquals(storedHash))
            assertEquals(initial.sessionVersion, user.sessionVersion)
            assertEquals(
                initial.updatedAt?.toInstant(),
                user.updatedAt?.toInstant()
            )
            assertTrue(
                bcryptVerifier.verify(
                    oldPassword.toByteArray(Charsets.UTF_8),
                    storedHash
                ).verified
            )
        }

        listOf(
            "",
            "not-a-token",
            "0".repeat(63),
            "0".repeat(65),
            "A".repeat(64),
            "g".repeat(64)
        ).forEach { rawToken ->
            assertEquals(
                ResetPasswordResult.InvalidOrExpired,
                reset(service, rawToken, newPassword),
                "token '$rawToken' should be rejected"
            )
            assertUnchanged()
        }

        assertEquals(
            ResetPasswordResult.InvalidOrExpired,
            reset(service, "0".repeat(64), newPassword)
        )
        assertUnchanged()

        requestReset(service, email)
        val expiredRawToken = emailSender.rawTokens().single()
        clock.advanceBy(Duration.ofHours(1).plusSeconds(1))
        assertEquals(
            ResetPasswordResult.InvalidOrExpired,
            reset(service, expiredRawToken, newPassword)
        )
        assertUnchanged()

        requestReset(service, email)
        val rawToken = emailSender.rawTokens().last()
        assertEquals(
            ResetPasswordResult.Reset,
            reset(service, rawToken, newPassword)
        )
        val afterReset = assertNotNull(findUser(email))
        val resetHash =
            assertNotNull(afterReset.passwordHash).array().copyOf()
        assertTrue(
            bcryptVerifier.verify(
                newPassword.toByteArray(Charsets.UTF_8),
                resetHash
            ).verified
        )

        assertEquals(
            ResetPasswordResult.InvalidOrExpired,
            reset(service, rawToken, "another-valid-password")
        )
        val afterReuse = assertNotNull(findUser(email))
        assertTrue(
            resetHash.contentEquals(
                assertNotNull(afterReuse.passwordHash).array().copyOf()
            )
        )
        assertEquals(
            afterReset.sessionVersion,
            afterReuse.sessionVersion
        )
        assertEquals(
            afterReset.updatedAt?.toInstant(),
            afterReuse.updatedAt?.toInstant()
        )
        assertTrue(tokenRows(userId).isEmpty())
    }

    @Test
    fun concurrentPasswordResetSucceedsOnce() {
        val service = accountService()
        val oldPassword = "original-secret-password"
        val newPassword = "replacement-secret-password"
        repeat(4) { round ->
            val email = uniqueEmail("reset-race-$round")
            seedUser(
                email,
                oldPassword,
                verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC)
            )
            requestReset(service, email)
            val rawToken = emailSender.rawTokens().last()
            val barrier = CyclicBarrier(2)

            val results = runBlocking {
                listOf(
                    async(Dispatchers.IO) {
                        barrier.await(10, TimeUnit.SECONDS)
                        service.resetPassword(rawToken, newPassword)
                    },
                    async(Dispatchers.IO) {
                        barrier.await(10, TimeUnit.SECONDS)
                        service.resetPassword(rawToken, newPassword)
                    }
                ).awaitAll()
            }

            assertEquals(
                1,
                results.count { it == ResetPasswordResult.Reset },
                "round $round"
            )
            assertEquals(
                1,
                results.count {
                    it == ResetPasswordResult.InvalidOrExpired
                },
                "round $round"
            )
            val user = assertNotNull(findUser(email))
            assertTrue(
                bcryptVerifier.verify(
                    newPassword.toByteArray(Charsets.UTF_8),
                    assertNotNull(user.passwordHash).array()
                ).verified,
                "round $round"
            )
            assertEquals(1L, user.sessionVersion, "round $round")
            assertTrue(
                tokenRows(assertNotNull(user.id)).isEmpty(),
                "round $round"
            )
        }
    }

    @Test
    fun resetPasswordValidationUsesUtf8Boundaries() {
        val service = accountService()
        val sevenBytes = "a".repeat(5) + "é"
        val eightBytes = "a".repeat(6) + "é"
        val seventyTwoBytes = "a".repeat(70) + "é"
        val seventyThreeBytes = "a".repeat(71) + "é"
        assertEquals(7, sevenBytes.toByteArray(Charsets.UTF_8).size)
        assertEquals(8, eightBytes.toByteArray(Charsets.UTF_8).size)
        assertEquals(
            72,
            seventyTwoBytes.toByteArray(Charsets.UTF_8).size
        )
        assertEquals(
            73,
            seventyThreeBytes.toByteArray(Charsets.UTF_8).size
        )

        val email = uniqueEmail("utf8-eight")
        val oldPassword = "original-secret-password"
        seedUser(
            email,
            oldPassword,
            verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC)
        )
        val userId = assertNotNull(findUser(email)).id!!
        requestReset(service, email)
        val rawToken = emailSender.rawTokens().single()

        listOf(sevenBytes, seventyThreeBytes).forEach { invalid ->
            when (val result = reset(service, rawToken, invalid)) {
                is ResetPasswordResult.Invalid -> assertEquals(
                    "Password must be 8 to 72 bytes",
                    result.error
                )
                else -> error("Expected invalid password, got $result")
            }
        }
        assertEquals(1, tokenRows(userId).size)
        assertTrue(
            bcryptVerifier.verify(
                oldPassword.toByteArray(Charsets.UTF_8),
                assertNotNull(findUser(email)).passwordHash!!.array()
            ).verified
        )

        assertEquals(
            ResetPasswordResult.InvalidOrExpired,
            reset(service, "0".repeat(64), eightBytes)
        )
        assertEquals(
            ResetPasswordResult.InvalidOrExpired,
            reset(service, "not-a-token", seventyTwoBytes)
        )
        assertEquals(1, tokenRows(userId).size)
        assertTrue(
            bcryptVerifier.verify(
                oldPassword.toByteArray(Charsets.UTF_8),
                assertNotNull(findUser(email)).passwordHash!!.array()
            ).verified
        )

        assertEquals(
            ResetPasswordResult.Reset,
            reset(service, rawToken, eightBytes)
        )
        assertTrue(
            bcryptVerifier.verify(
                eightBytes.toByteArray(Charsets.UTF_8),
                assertNotNull(findUser(email)).passwordHash!!.array()
            ).verified
        )

        val secondEmail = uniqueEmail("utf8-seventy-two")
        seedUser(
            secondEmail,
            oldPassword,
            verifiedAt = FixedResetInstant.atZone(ZoneOffset.UTC)
        )
        emailSender.clear()
        requestReset(service, secondEmail)
        val secondToken = emailSender.rawTokens().single()
        assertEquals(
            ResetPasswordResult.Reset,
            reset(service, secondToken, seventyTwoBytes)
        )
        assertTrue(
            bcryptVerifier.verify(
                seventyTwoBytes.toByteArray(Charsets.UTF_8),
                assertNotNull(findUser(secondEmail)).passwordHash!!.array()
            ).verified
        )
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

    private fun reset(
        service: AccountService,
        rawToken: String,
        password: String?
    ): ResetPasswordResult = runBlocking {
        service.resetPassword(rawToken, password)
    }

    private fun setUpdatedAt(userId: Long, instant: Instant) {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf(
                    "UPDATE user_t SET updated_at = ? WHERE id = ?",
                    Timestamp.from(instant),
                    userId
                )
            )
        }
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
