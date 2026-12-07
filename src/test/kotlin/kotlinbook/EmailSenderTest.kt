package kotlinbook

import kotlinbook.account.LogEmailSender
import kotlinbook.account.SmtpEmailSender
import kotlinbook.account.createEmailSender
import kotlinbook.util.testAppConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EmailSenderTest {
    @Test
    fun logModeCreatesLogSender() {
        assertIs<LogEmailSender>(createEmailSender(testAppConfig))
    }

    @Test
    fun smtpModeRequiresHostFromAndBaseUrl() {
        val validSmtpConfig = testAppConfig.copy(
            emailDelivery = "smtp",
            smtpHost = "smtp.example.com",
            emailFrom = "no-reply@example.com",
            publicBaseUrl = "http://localhost:4207"
        )

        listOf(
            "smtpHost" to validSmtpConfig.copy(smtpHost = " "),
            "emailFrom" to validSmtpConfig.copy(emailFrom = ""),
            "publicBaseUrl" to validSmtpConfig.copy(publicBaseUrl = "  ")
        ).forEach { (field, config) ->
            assertFailsWith<IllegalArgumentException>(
                message = "blank $field should fail"
            ) {
                createEmailSender(config)
            }
        }
    }

    @Test
    fun unsupportedEmailDeliveryModeFails() {
        assertFailsWith<IllegalArgumentException> {
            createEmailSender(
                testAppConfig.copy(emailDelivery = "carrier-pigeon")
            )
        }
    }

    @Test
    fun smtpModeUsesConfiguredPortAndTls() {
        val sender = createSmtpSender(
            smtpPort = 587,
            smtpStartTls = true
        )

        assertEquals(587, sender.port)
        assertTrue(sender.startTls)
    }

    @Test
    fun startTlsRequiredFollowsConfiguredSetting() {
        val enabled = createSmtpSender(smtpStartTls = true)
        assertTrue(enabled.startTls)
        assertTrue(enabled.startTlsRequired)

        val disabled = createSmtpSender(smtpStartTls = false)
        assertFalse(disabled.startTls)
        assertFalse(disabled.startTlsRequired)
    }

    @Test
    fun smtpTimeoutsAreBoundedAndNonZero() {
        val sender = createSmtpSender()

        listOf(
            sender.connectionTimeoutMillis,
            sender.readTimeoutMillis,
            sender.writeTimeoutMillis
        ).forEach { timeout ->
            assertTrue(timeout > 0)
            assertTrue(timeout <= 60_000)
        }
        assertEquals(10_000, sender.connectionTimeoutMillis)
        assertEquals(10_000, sender.readTimeoutMillis)
        assertEquals(10_000, sender.writeTimeoutMillis)
    }

    @Test
    fun smtpUsernameRequiresPassword() {
        assertFailsWith<IllegalArgumentException> {
            createSmtpSender(
                smtpUsername = "smtp-user",
                smtpPassword = ""
            )
        }
    }

    @Test
    fun invalidSmtpPortFails() {
        listOf(0, 65_536).forEach { port ->
            assertFailsWith<IllegalArgumentException> {
                createSmtpSender(smtpPort = port)
            }
        }
    }

    private fun createSmtpSender(
        smtpHost: String = "smtp.example.com",
        smtpPort: Int = 587,
        smtpStartTls: Boolean = true,
        smtpUsername: String = "",
        smtpPassword: String = "",
        emailFrom: String = "no-reply@example.com",
        publicBaseUrl: String = "http://localhost:4207"
    ): SmtpEmailSender =
        assertIs<SmtpEmailSender>(
            createEmailSender(
                testAppConfig.copy(
                    emailDelivery = "smtp",
                    smtpHost = smtpHost,
                    smtpPort = smtpPort,
                    smtpStartTls = smtpStartTls,
                    smtpUsername = smtpUsername,
                    smtpPassword = smtpPassword,
                    emailFrom = emailFrom,
                    publicBaseUrl = publicBaseUrl
                )
            )
        )
}
