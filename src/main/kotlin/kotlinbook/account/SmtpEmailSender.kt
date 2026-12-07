package kotlinbook.account

import jakarta.mail.Authenticator
import jakarta.mail.Message
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import kotlinbook.WebappConfig
import java.util.Properties

class SmtpEmailSender(config: WebappConfig) : EmailSender {
    internal val host: String = config.smtpHost.trim()
    internal val port: Int = config.smtpPort
    internal val startTls: Boolean = config.smtpStartTls
    internal val startTlsRequired: Boolean = startTls
    internal val connectionTimeoutMillis: Int = SMTP_TIMEOUT_MILLIS
    internal val readTimeoutMillis: Int = SMTP_TIMEOUT_MILLIS
    internal val writeTimeoutMillis: Int = SMTP_TIMEOUT_MILLIS

    private val senderAddress: String = config.emailFrom.trim()
    private val username: String = config.smtpUsername.trim()
    private val password: String = config.smtpPassword
    private val session: Session

    init {
        require(config.publicBaseUrl.isNotBlank()) {
            "publicBaseUrl must not be blank"
        }
        require(host.isNotEmpty()) {
            "smtpHost must not be blank"
        }
        require(senderAddress.isNotEmpty()) {
            "emailFrom must not be blank"
        }
        require(port in 1..65535) {
            "smtpPort must be between 1 and 65535"
        }
        require(username.isEmpty() || password.isNotEmpty()) {
            "smtpPassword must not be blank when smtpUsername is set"
        }

        val properties = Properties().apply {
            setProperty("mail.smtp.host", host)
            setProperty("mail.smtp.port", port.toString())
            setProperty("mail.smtp.starttls.enable", startTls.toString())
            setProperty(
                "mail.smtp.starttls.required",
                startTlsRequired.toString()
            )
            setProperty(
                "mail.smtp.connectiontimeout",
                connectionTimeoutMillis.toString()
            )
            setProperty("mail.smtp.timeout", readTimeoutMillis.toString())
            setProperty(
                "mail.smtp.writetimeout",
                writeTimeoutMillis.toString()
            )
            setProperty("mail.smtp.auth", username.isNotEmpty().toString())
        }

        session = Session.getInstance(
            properties,
            if (username.isEmpty()) {
                null
            } else {
                object : Authenticator() {
                    override fun getPasswordAuthentication() =
                        PasswordAuthentication(username, password)
                }
            }
        )
    }

    override fun send(message: AccountEmail) {
        val mimeMessage = MimeMessage(session).apply {
            setFrom(InternetAddress(senderAddress))
            setRecipient(
                Message.RecipientType.TO,
                InternetAddress(message.to)
            )
            subject = message.subject
            setText(message.text)
        }

        Transport.send(mimeMessage)
    }

    private companion object {
        const val SMTP_TIMEOUT_MILLIS = 10_000
    }
}
