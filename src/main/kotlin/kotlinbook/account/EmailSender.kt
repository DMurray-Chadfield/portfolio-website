package kotlinbook.account

import kotlinbook.WebappConfig
import org.slf4j.LoggerFactory

data class AccountEmail(
    val to: String,
    val subject: String,
    val text: String
)

interface EmailSender {
    fun send(message: AccountEmail)
}

class LogEmailSender : EmailSender {
    override fun send(message: AccountEmail) {
        log.info(
            "Development email to {} with subject '{}':\n{}",
            message.to,
            message.subject,
            message.text
        )
    }

    private companion object {
        private val log = LoggerFactory.getLogger(LogEmailSender::class.java)
    }
}

fun createEmailSender(config: WebappConfig): EmailSender =
    when (config.emailDelivery.trim().lowercase()) {
        "log" -> LogEmailSender()
        "smtp" -> SmtpEmailSender(config)
        else -> throw IllegalArgumentException(
            "Unsupported emailDelivery mode: ${config.emailDelivery}"
        )
    }
