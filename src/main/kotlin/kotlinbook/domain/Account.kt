package kotlinbook.domain

import java.sql.Timestamp
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

data class SignupInput(
    val email: String?,
    val password: String?,
    val name: String?,
    val tosAccepted: Boolean?
)

sealed class SignupResult {
    object Accepted : SignupResult()
    data class Invalid(val error: String) : SignupResult()
}

sealed class VerifyEmailResult {
    object Verified : VerifyEmailResult()
    object InvalidOrExpired : VerifyEmailResult()
}

sealed class ResetPasswordResult {
    object Reset : ResetPasswordResult()
    object InvalidOrExpired : ResetPasswordResult()
    data class Invalid(val error: String) : ResetPasswordResult()
}

private fun Any?.toZonedTimestamp(): ZonedDateTime = when (this) {
    is OffsetDateTime -> this.toZonedDateTime()
    is Timestamp -> this.toInstant().atZone(ZoneOffset.UTC)
    else -> throw IllegalArgumentException(
        "Unexpected timestamp type: ${this?.javaClass}"
    )
}

data class EmailVerificationToken(
    val id: Long,
    val userId: Long,
    val tokenHash: String,
    val createdAt: ZonedDateTime,
    val expiresAt: ZonedDateTime
) {
    companion object {
        fun fromRow(row: Map<String, Any?>) = EmailVerificationToken(
            id = row["id"] as Long,
            userId = row["user_id"] as Long,
            tokenHash = (row["token_hash"] as String).trim(),
            createdAt = row["created_at"].toZonedTimestamp(),
            expiresAt = row["expires_at"].toZonedTimestamp()
        )
    }
}

data class PasswordResetToken(
    val id: Long,
    val userId: Long,
    val tokenHash: String,
    val createdAt: ZonedDateTime,
    val expiresAt: ZonedDateTime
) {
    companion object {
        fun fromRow(row: Map<String, Any?>) = PasswordResetToken(
            id = row["id"] as Long,
            userId = row["user_id"] as Long,
            tokenHash = (row["token_hash"] as String).trim(),
            createdAt = row["created_at"].toZonedTimestamp(),
            expiresAt = row["expires_at"].toZonedTimestamp()
        )
    }
}
