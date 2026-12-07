package kotlinbook

import kotlinbook.util.testAppConfig
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

class WebappConfigTest {
    @Test
    fun configurationLogMasksSecretsCompletely() {
        val config = testAppConfig.copy(
            smtpUsername = "smtp-user-secret",
            smtpPassword = "smtp-password-secret",
            publicBaseUrl = "https://example.com",
            cookieEncryptionKey = "cookie-encryption-secret",
            cookieSigningKey = "cookie-signing-secret",
            rememberMeKey = "remember-me-secret",
            kitchenWhitelist = setOf("kitchen-secret@example.com")
        )

        val log = formatConfigForLogging(config)

        listOf(
            "smtp-user-secret",
            "smtp-password-secret",
            "https://example.com",
            "cookie-encryption-secret",
            "cookie-signing-secret",
            "remember-me-secret",
            "kitchen-secret@example.com"
        ).forEach { secret ->
            assertFalse(log.contains(secret), "log leaked $secret")
        }
        listOf(
            "smtpUsername = *****",
            "smtpPassword = *****",
            "publicBaseUrl = *****",
            "cookieEncryptionKey = *****",
            "cookieSigningKey = *****",
            "rememberMeKey = *****",
            "kitchenWhitelist = *****"
        ).forEach { masked ->
            assertContains(log, masked)
        }
    }

    @Test
    fun configurationLogKeepsNonSecretDiagnostics() {
        val config = testAppConfig.copy(
            smtpHost = "smtp.example.com",
            smtpPort = 587,
            smtpStartTls = true,
            emailFrom = "no-reply@example.com",
            emailDelivery = "smtp",
            termsVersion = "2026-12-03"
        )

        val log = formatConfigForLogging(config)

        listOf(
            "smtpHost = smtp.example.com",
            "smtpPort = 587",
            "smtpStartTls = true",
            "emailFrom = no-reply@example.com",
            "emailDelivery = smtp",
            "termsVersion = 2026-12-03"
        ).forEach { diagnostic ->
            assertContains(log, diagnostic)
        }
    }
}
