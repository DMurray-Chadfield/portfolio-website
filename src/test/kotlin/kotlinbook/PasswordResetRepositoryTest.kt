package kotlinbook

import kotlinbook.account.hashAccountToken
import kotlinbook.db.deleteExpiredPasswordResetTokens
import kotlinbook.db.deletePasswordResetTokensForUser
import kotlinbook.db.findPasswordResetTokenByHash
import kotlinbook.db.getUser
import kotlinbook.db.insertPasswordResetToken
import kotlinbook.db.latestPasswordResetTokenCreatedAt
import kotlinbook.db.updatePasswordAndIncrementSessionVersion
import kotlinbook.util.testTx
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PasswordResetRepositoryTest {
    @Test
    fun passwordResetTokenRoundTrip() = testTx { dbSess ->
        val userId = createUser(
            dbSess,
            email = "reset-round-trip@example.com",
            name = "Reset User",
            passwordText = "old-password",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )
        val rawToken = "reset-round-trip-token"
        val tokenHash = hashAccountToken(rawToken)
        val createdAt = ZonedDateTime.of(
            2026, 12, 21, 10, 15, 30, 0, ZoneOffset.UTC
        )
        val expiresAt = createdAt.plusHours(1)

        val tokenId = insertPasswordResetToken(
            dbSess,
            userId = userId,
            tokenHash = tokenHash,
            createdAt = createdAt,
            expiresAt = expiresAt
        )

        val token = findPasswordResetTokenByHash(dbSess, tokenHash)
        assertNotNull(token)
        assertEquals(tokenId, token.id)
        assertEquals(userId, token.userId)
        assertEquals(tokenHash, token.tokenHash)
        assertEquals(createdAt.toInstant(), token.createdAt.toInstant())
        assertEquals(expiresAt.toInstant(), token.expiresAt.toInstant())
    }

    @Test
    fun latestResetTokenAndExpiryCleanupSelectExpectedRows() = testTx { dbSess ->
        val userId = createUser(
            dbSess,
            email = "reset-latest@example.com",
            name = "Latest User",
            passwordText = "old-password",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )
        val otherUserId = createUser(
            dbSess,
            email = "reset-cleanup@example.com",
            name = "Cleanup User",
            passwordText = "old-password",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )
        val now = ZonedDateTime.of(
            2026, 12, 21, 12, 0, 0, 0, ZoneOffset.UTC
        )
        val olderHash = hashAccountToken("older-reset-token")
        val latestHash = hashAccountToken("latest-reset-token")
        val boundaryHash = hashAccountToken("boundary-reset-token")
        val futureHash = hashAccountToken("future-reset-token")

        insertPasswordResetToken(
            dbSess,
            userId = userId,
            tokenHash = olderHash,
            createdAt = now.minusHours(2),
            expiresAt = now.minusHours(1)
        )
        insertPasswordResetToken(
            dbSess,
            userId = userId,
            tokenHash = latestHash,
            createdAt = now.minusMinutes(5),
            expiresAt = now.plusMinutes(55)
        )
        insertPasswordResetToken(
            dbSess,
            userId = otherUserId,
            tokenHash = boundaryHash,
            createdAt = now.minusHours(1),
            expiresAt = now
        )
        insertPasswordResetToken(
            dbSess,
            userId = otherUserId,
            tokenHash = futureHash,
            createdAt = now,
            expiresAt = now.plusSeconds(1)
        )

        val latest = latestPasswordResetTokenCreatedAt(dbSess, userId)
        assertNotNull(latest)
        assertEquals(
            now.minusMinutes(5).toInstant(),
            latest.toInstant()
        )

        val deleted = deleteExpiredPasswordResetTokens(dbSess, now)
        assertEquals(2, deleted)
        assertNull(findPasswordResetTokenByHash(dbSess, olderHash))
        assertNull(findPasswordResetTokenByHash(dbSess, boundaryHash))
        assertNotNull(findPasswordResetTokenByHash(dbSess, latestHash))
        assertNotNull(findPasswordResetTokenByHash(dbSess, futureHash))
    }

    @Test
    fun deleteResetTokensForUserLeavesOtherUsersTokens() = testTx { dbSess ->
        val userId = createUser(
            dbSess,
            email = "reset-target@example.com",
            name = "Target User",
            passwordText = "old-password",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )
        val otherUserId = createUser(
            dbSess,
            email = "reset-other@example.com",
            name = "Other User",
            passwordText = "old-password",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )
        val now = ZonedDateTime.of(
            2026, 12, 21, 12, 0, 0, 0, ZoneOffset.UTC
        )
        val firstHash = hashAccountToken("target-first-token")
        val secondHash = hashAccountToken("target-second-token")
        val otherHash = hashAccountToken("other-user-token")

        insertPasswordResetToken(
            dbSess, userId, firstHash, now, now.plusHours(1)
        )
        insertPasswordResetToken(
            dbSess, userId, secondHash, now, now.plusHours(1)
        )
        insertPasswordResetToken(
            dbSess, otherUserId, otherHash, now, now.plusHours(1)
        )

        val deleted = deletePasswordResetTokensForUser(dbSess, userId)

        assertEquals(2, deleted)
        assertNull(findPasswordResetTokenByHash(dbSess, firstHash))
        assertNull(findPasswordResetTokenByHash(dbSess, secondHash))
        assertNotNull(findPasswordResetTokenByHash(dbSess, otherHash))
    }

    @Test
    fun passwordUpdateChangesHashTimestampAndSessionVersion() = testTx { dbSess ->
        val userId = createUser(
            dbSess,
            email = "reset-password-update@example.com",
            name = "Password User",
            passwordText = "old-password",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )
        val before = assertNotNull(getUser(dbSess, userId))
        assertEquals(0L, before.sessionVersion)

        val newPasswordHash = bcryptHasher.hash(
            10,
            "new-password".toByteArray(Charsets.UTF_8)
        )
        val updatedAt = ZonedDateTime.of(
            2026, 12, 21, 13, 30, 0, 0, ZoneOffset.UTC
        )

        val updated = updatePasswordAndIncrementSessionVersion(
            dbSess,
            userId = userId,
            passwordHash = newPasswordHash,
            updatedAt = updatedAt
        )

        assertEquals(1, updated)
        val after = assertNotNull(getUser(dbSess, userId))
        assertEquals(1L, after.sessionVersion)
        assertEquals(updatedAt.toInstant(), after.updatedAt?.toInstant())
        val storedHash = assertNotNull(after.passwordHash).array().copyOf()
        assertTrue(newPasswordHash.contentEquals(storedHash))
        assertTrue(
            bcryptVerifier.verify(
                "new-password".toByteArray(Charsets.UTF_8),
                storedHash
            ).verified
        )
    }

    @Test
    fun newUserStartsAtSessionVersionZero() = testTx { dbSess ->
        val userId = createUser(
            dbSess,
            email = "reset-new-user@example.com",
            name = "New User",
            passwordText = "old-password",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )

        val user = assertNotNull(getUser(dbSess, userId))
        assertEquals(0L, user.sessionVersion)
    }
}
