package kotlinbook


import kotlinbook.db.getUser
import kotlinbook.db.listUsers
import kotlinbook.db.mapFromRow
import kotlinbook.domain.User
import kotlinbook.util.testDataSource
import kotlinbook.util.testTx
import at.favre.lib.crypto.bcrypt.BCrypt
import kotliquery.queryOf
import kotliquery.sessionOf
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Arrays
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserTest {
    @Test
    fun testHelloWorld() {
        assertEquals(1, 1)
    }

    @Test
    fun testCreateUser() {
        testTx {
            dbSess -> val userAId = createUser(
                dbSess,
                email = "test1@mail.com",
                name = "Test User 1",
                passwordText = "1234"
            )
            val userBId = createUser(
                dbSess,
                email = "test2@mail.com",
                name = "Test User 2",
                passwordText = "5678"
            )

            assertNotEquals(userAId, userBId)
        }
    }

    @Test
    fun testRollbackAfterTransaction() {
        testTx {
            dbSess -> val userAId = createUser(
                dbSess,
                email = "test1@mail.com",
                name = "Test User 1",
                passwordText = "1234"
            )
        }
    }

    @Test
    fun testListUsers() {
        testTx {
            dbSess ->
                val usersBefore = listUsers(dbSess)

                val userAId = createUser(dbSess,
                    email = "augustlilleaas@me.com",
                    name = "August Lilleaas",
                    passwordText = "1234"
                )

                val userBId = createUser(dbSess,
                    email = "august@augustl.com",
                    name = "August Lilleaas",
                    passwordText = "1234"
                )

                val usersAfter = listUsers(dbSess)
                assertEquals(2, usersAfter.size - usersBefore.size)
                assertNotNull(usersAfter.find {it.id == userAId})
                assertNotNull(usersAfter.find {it.id == userBId})
        }
    }

    @Test
    fun testGetUser() {
        testTx {
            dbSess ->
                val userId = createUser(
                    dbSess,
                    email = "someeamil@mail.com",
                    name = "some fella",
                    passwordText = "1234",
                    tosAccepted = true
                )

                assertNull(getUser(dbSess, -9000))

                val user = getUser(dbSess, userId)
                assertNotNull(user)
                assertEquals(user.email, "someeamil@mail.com")
        }
    }

    @Test
    fun emailNormalizationTrimsAndLowercases() {
        assertEquals(
            "user@example.com",
            normalizeAccountEmail(" User@Example.COM ")
        )
    }

    @Test
    fun createUserRoundTripsVerificationAndTermsMetadata() = testTx { dbSess ->
        val verifiedAt =
            ZonedDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC)
        val acceptedAt =
            ZonedDateTime.of(2026, 2, 3, 4, 5, 6, 0, ZoneOffset.UTC)

        val userId = createUser(
            dbSess,
            email = "metadata@example.com",
            name = "Metadata User",
            passwordText = "1234",
            tosAccepted = true,
            emailVerifiedAt = verifiedAt,
            tosVersion = "2026-01",
            tosAcceptedAt = acceptedAt
        )

        val user = getUser(dbSess, userId)
        assertNotNull(user)
        assertEquals(
            verifiedAt.toInstant(),
            user.emailVerifiedAt?.toInstant()
        )
        assertEquals("2026-01", user.tosVersion)
        assertEquals(
            acceptedAt.toInstant(),
            user.tosAcceptedAt?.toInstant()
        )
    }

    @Test
    fun authenticateVerifiedUserReturnsSuccess() = testTx { dbSess ->
        val userId = createUser(
            dbSess,
            email = "verified@example.com",
            name = "Verified User",
            passwordText = "1234",
            emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
        )

        assertEquals(
            AuthenticationResult.Success(userId, 0),
            authenticateUser(dbSess, "verified@example.com", "1234")
        )
    }

    @Test
    fun authenticateUnverifiedUserReturnsEmailNotVerified() =
        testTx { dbSess ->
            createUser(
                dbSess,
                email = "user-unverified@example.com",
                name = "Unverified User",
                passwordText = "1234"
            )

            assertEquals(
                AuthenticationResult.EmailNotVerified,
                authenticateUser(
                    dbSess,
                    "user-unverified@example.com",
                    "1234"
                )
            )
        }

    @Test
    fun authenticateRejectsWrongPasswordAndUnknownEmail() =
        testTx { dbSess ->
            createUser(
                dbSess,
                email = "verified@example.com",
                name = "Verified User",
                passwordText = "1234",
                emailVerifiedAt = ZonedDateTime.now(ZoneOffset.UTC)
            )

            assertEquals(
                AuthenticationResult.InvalidCredentials,
                authenticateUser(dbSess, "verified@example.com", "wrong")
            )
            assertEquals(
                AuthenticationResult.InvalidCredentials,
                authenticateUser(dbSess, "missing@example.com", "1234")
            )
        }

    @Test
    fun createUserDefaultsToUnverified() = testTx { dbSess ->
        val userId = createUser(
            dbSess,
            email = "default@example.com",
            name = "Default User",
            passwordText = "1234"
        )

        assertNull(getUser(dbSess, userId)?.emailVerifiedAt)
    }

    @Test
    fun repeatableSeedUserIsVerifiedOnFreshDatabase() {
        sessionOf(testDataSource).use { dbSess ->
            val row = dbSess.single(
                queryOf(
                    "SELECT * FROM user_t WHERE email = ?",
                    "august@crud.business"
                ),
                ::mapFromRow
            )

            assertNotNull(row)
            assertNotNull(User.fromRow(row).emailVerifiedAt)
        }
    }

    @Test
    fun testUserPasswordSalting() = testTx { dbSess ->
        val userAId = createUser(
            dbSess,
            email = "a@b.com",
            name = "A",
            passwordText = "1234",
            tosAccepted = true
        )

        val userBId = createUser(
            dbSess,
            email = "x@b.com",
            name = "X",
            passwordText = "1234",
            tosAccepted = true
        )

        val userAHash = dbSess.single(
            queryOf("SELECT * FROM user_t WHERE id = ?", userAId),
            ::mapFromRow
        )!!["password_hash"] as ByteArray

        val userBHash = dbSess.single(
            queryOf("SELECT * FROM user_t WHERE id = ?", userBId),
            ::mapFromRow
        )!!["password_hash"] as ByteArray

        assertFalse(Arrays.equals(userAHash, userBHash))
    }

    @Test
    fun existingBcryptHashesStillVerify() {
        val legacyTen = BCrypt.withDefaults().hash(
            10,
            "legacy-password-ten".toByteArray(Charsets.UTF_8)
        )
        val legacyTwelve = BCrypt.withDefaults().hash(
            12,
            "legacy-password-twelve".toByteArray(Charsets.UTF_8)
        )

        assertTrue(
            bcryptVerifier.verify(
                "legacy-password-ten".toByteArray(Charsets.UTF_8),
                legacyTen
            ).verified
        )
        assertTrue(
            bcryptVerifier.verify(
                "legacy-password-twelve".toByteArray(Charsets.UTF_8),
                legacyTwelve
            ).verified
        )
        assertFalse(
            bcryptVerifier.verify(
                "wrong-password".toByteArray(Charsets.UTF_8),
                legacyTen
            ).verified
        )

        val freshHash = bcryptHasher.hash(
            10,
            "fresh-password".toByteArray(Charsets.UTF_8)
        )
        assertTrue(
            BCrypt.verifyer().verify(
                "fresh-password".toByteArray(Charsets.UTF_8),
                freshHash
            ).verified
        )
    }
}
