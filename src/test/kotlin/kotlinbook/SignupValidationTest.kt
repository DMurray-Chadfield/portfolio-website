package kotlinbook

import kotlinbook.account.AccountService
import kotlinbook.db.findUserByEmail
import kotlinbook.domain.SignupInput
import kotlinbook.domain.SignupResult
import kotlinbook.util.FakeEmailSender
import kotlinbook.util.testAppConfig
import kotlinbook.util.testDataSource
import kotlinbook.web.validation.validateEmail
import kotlinbook.web.validation.validateName
import kotlinbook.web.validation.validatePassword
import kotlinbook.web.validation.validateTosAccepted
import kotliquery.queryOf
import kotliquery.sessionOf
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class SignupValidationTest {
    private val emailSender = FakeEmailSender()
    private val accountService = AccountService(
        testDataSource,
        emailSender,
        testAppConfig
    )

    @AfterTest
    fun deleteTestAccounts() {
        sessionOf(testDataSource).use { dbSess ->
            dbSess.update(
                queryOf("DELETE FROM user_t WHERE email LIKE ?", "%@signup.test")
            )
        }
    }

    @Test
    fun signupValidationUsesUtf8Boundaries() {
        listOf(
            "1234567",
            "a".repeat(73),
            "\u00e9".repeat(37),
            "a".repeat(71) + "\u00e9"
        ).forEach { password ->
            assertTrue(
                passwordError(password)?.isNotBlank() == true,
                "expected rejection for " +
                    "${password.toByteArray(Charsets.UTF_8).size}-byte password"
            )
        }

        listOf(
            "12345678",
            "a".repeat(72),
            "\u00e9".repeat(4),
            "\u3042".repeat(24)
        ).forEach { password ->
            assertEquals(
                password,
                validPassword(password),
                "expected acceptance for " +
                    "${password.toByteArray(Charsets.UTF_8).size}-byte password"
            )
        }

        val paddedPassword = "  123456  "
        assertEquals(paddedPassword, validPassword(paddedPassword))
        assertTrue(passwordError(null)?.isNotBlank() == true)
        assertTrue(passwordError(12345678)?.isNotBlank() == true)

        val paddedEmail = uniqueEmail("pw-padded")
        assertEquals(
            SignupResult.Accepted,
            signup(paddedEmail, paddedPassword)
        )
        val hash = assertNotNull(findUser(paddedEmail)).let {
            assertNotNull(it.passwordHash).array()
        }
        assertTrue(
            bcryptVerifier.verify(
                paddedPassword.toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )
        assertTrue(
            !bcryptVerifier.verify(
                "123456".toByteArray(Charsets.UTF_8),
                hash
            ).verified
        )

        val rejectedEmail = uniqueEmail("pw-reject")
        assertIs<SignupResult.Invalid>(signup(rejectedEmail, "1234567"))
        assertNull(findUser(rejectedEmail))
    }

    @Test
    fun signupValidationRejectsBlankPasswordAndMissingTerms() {
        listOf("", " ".repeat(10), null).forEach { password ->
            assertTrue(
                passwordError(password)?.isNotBlank() == true,
                "expected rejection for blank password"
            )
            assertIs<SignupResult.Invalid>(
                signup(uniqueEmail("blank-pw"), password)
            )
        }

        listOf(null, false, "true").forEach { tosAccepted ->
            assertTrue(
                tosAcceptedError(tosAccepted)?.isNotBlank() == true,
                "expected rejection for tosAccepted '$tosAccepted'"
            )
        }
        assertEquals(true, validTosAccepted(true))

        listOf(null, false).forEach { tosAccepted ->
            assertIs<SignupResult.Invalid>(
                signup(
                    uniqueEmail("missing-tos"),
                    "valid-password",
                    tosAccepted = tosAccepted
                )
            )
        }

        val rejectedEmail = uniqueEmail("rejected")
        val invalid = assertIs<SignupResult.Invalid>(
            signup(rejectedEmail, "valid-password", tosAccepted = false)
        )
        assertTrue(invalid.error.isNotBlank())
        assertNull(findUser(rejectedEmail))
    }

    @Test
    fun signupValidationNormalizesEmailAndChecksLength() {
        val rawEmail = "  Normal-Case-${UUID.randomUUID()}@Signup.TEST "
        assertEquals(normalizeAccountEmail(rawEmail), validEmail(rawEmail))

        assertEquals(
            SignupResult.Accepted,
            signup(rawEmail, "valid-password")
        )
        val normalized = normalizeAccountEmail(rawEmail)
        val user = assertNotNull(findUser(normalized))
        assertEquals(normalized, user.email)

        listOf(
            null,
            42,
            true,
            "",
            "   ",
            "not-an-email",
            "a@b",
            "a b@c.com",
            "a@b c.com",
            "a@@b.com",
            "a@b..com",
            "a".repeat(244) + "@signup.test"
        ).forEach { email ->
            assertTrue(
                emailError(email)?.isNotBlank() == true,
                "expected rejection for '$email'"
            )
            if (email is String) {
                assertIs<SignupResult.Invalid>(
                    signup(email, "valid-password"),
                    "expected rejection for '$email'"
                )
            }
        }

        val maxLengthEmail = "a".repeat(243) + "@signup.test"
        assertEquals(maxLengthEmail, validEmail(maxLengthEmail))
        assertEquals(
            SignupResult.Accepted,
            signup(maxLengthEmail, "valid-password")
        )
        assertNotNull(findUser(maxLengthEmail))
    }

    @Test
    fun optionalNameBecomesNullWhenBlankAndRejects256Characters() {
        assertNull(validName(null))
        assertNull(validName(""))
        assertNull(validName("   "))

        listOf(123, true).forEach { name ->
            assertTrue(
                nameError(name)?.isNotBlank() == true,
                "expected rejection for name '$name'"
            )
        }

        listOf(null, "", "   ").forEach { name ->
            val email = uniqueEmail("name-blank")
            assertEquals(
                SignupResult.Accepted,
                signup(email, "valid-password", name = name)
            )
            assertNull(assertNotNull(findUser(email)).name)
        }

        val maxName = "a".repeat(255)
        assertEquals(maxName, validName(maxName))
        val maxEmail = uniqueEmail("name-max")
        assertEquals(
            SignupResult.Accepted,
            signup(maxEmail, "valid-password", name = maxName)
        )
        assertEquals(maxName, assertNotNull(findUser(maxEmail)).name)

        assertTrue(nameError("a".repeat(256))?.isNotBlank() == true)
        assertIs<SignupResult.Invalid>(
            signup(
                uniqueEmail("name-long"),
                "valid-password",
                name = "a".repeat(256)
            )
        )
    }

    private fun passwordError(password: Any?): String? =
        validatePassword(password).fold({ it.error }, { null })

    private fun validPassword(password: Any?): String =
        validatePassword(password).fold(
            { fail("expected valid password, got '${it.error}'") },
            { it }
        )

    private fun emailError(email: Any?): String? =
        validateEmail(email).fold({ it.error }, { null })

    private fun validEmail(email: Any?): String =
        validateEmail(email).fold(
            { fail("expected valid e-mail, got '${it.error}'") },
            { it }
        )

    private fun nameError(name: Any?): String? =
        validateName(name).fold({ it.error }, { null })

    private fun validName(name: Any?): String? =
        validateName(name).fold(
            { fail("expected valid name, got '${it.error}'") },
            { it }
        )

    private fun tosAcceptedError(tosAccepted: Any?): String? =
        validateTosAccepted(tosAccepted).fold({ it.error }, { null })

    private fun validTosAccepted(tosAccepted: Any?): Boolean =
        validateTosAccepted(tosAccepted).fold(
            { fail("expected valid terms acceptance, got '${it.error}'") },
            { it }
        )

    private fun uniqueEmail(label: String) =
        "$label-${UUID.randomUUID()}@signup.test"

    private fun signup(
        email: String?,
        password: String?,
        name: String? = null,
        tosAccepted: Boolean? = true
    ): SignupResult {
        return runBlocking {
            accountService.signup(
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
}
