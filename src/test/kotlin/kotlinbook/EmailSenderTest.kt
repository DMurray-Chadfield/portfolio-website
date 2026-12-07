package kotlinbook

import kotlinbook.account.LogEmailSender
import kotlinbook.account.SmtpEmailSender
import kotlinbook.account.createEmailSender
import kotlinbook.util.testAppConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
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
        val sender = createEmailSender(
            testAppConfig.copy(
                emailDelivery = "smtp",
                smtpHost = "smtp.example.com",
                smtpPort = 587,
                smtpStartTls = true,
                emailFrom = "no-reply@example.com",
                publicBaseUrl = "http://localhost:4207"
            )
        )

        assertIs<SmtpEmailSender>(sender)
        assertEquals(587, sender.port)
        assertTrue(sender.startTls)
    }
}
