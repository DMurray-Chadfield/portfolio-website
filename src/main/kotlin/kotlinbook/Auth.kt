package kotlinbook

import at.favre.lib.crypto.bcrypt.BCrypt
import at.favre.lib.crypto.bcrypt.LongPasswordStrategies
import io.ktor.server.auth.Principal
import io.ktor.util.hex
import kotlinbook.db.mapFromRow
import kotlinbook.domain.User
import kotliquery.Session
import kotliquery.queryOf
import java.security.SecureRandom
import java.sql.Timestamp
import java.time.ZonedDateTime

val bcryptHasher = BCrypt.with(
    LongPasswordStrategies.truncate(BCrypt.Version.VERSION_2A)
)
val bcryptVerifier = BCrypt.verifyer(
    BCrypt.Version.VERSION_2A,
    LongPasswordStrategies.truncate(BCrypt.Version.VERSION_2A)
)

sealed class AuthenticationResult {
    data class Success(
        val userId: Long,
        val sessionVersion: Long
    ) : AuthenticationResult()
    object EmailNotVerified : AuthenticationResult()
    object InvalidCredentials : AuthenticationResult()
}

fun normalizeAccountEmail(value: String): String =
    value.trim().lowercase()

fun authenticateUser(
    dbSession: Session,
    email: String,
    passwordText: String
): AuthenticationResult {
    return dbSession.single(
        queryOf(
            "SELECT * FROM user_t WHERE email = ?",
            normalizeAccountEmail(email)
        ),
        ::mapFromRow
    )?.let {
        val pwHash = it["password_hash"] as ByteArray

        if (!bcryptVerifier.verify(
                passwordText.toByteArray(Charsets.UTF_8),
                pwHash
            ).verified
        ) {
            return AuthenticationResult.InvalidCredentials
        }

        return if (it["email_verified_at"] == null) {
            AuthenticationResult.EmailNotVerified
        } else {
            AuthenticationResult.Success(
                it["id"] as Long,
                it["session_version"] as Long
            )
        }
    } ?: AuthenticationResult.InvalidCredentials
}

fun createUser(
    dbSession: Session,
    email: String,
    name: String?,
    passwordText: String,
    tosAccepted: Boolean = false,
    emailVerifiedAt: ZonedDateTime? = null,
    tosVersion: String? = null,
    tosAcceptedAt: ZonedDateTime? = null
): Long {
    val userId = dbSession.updateAndReturnGeneratedKey(
        queryOf(
            """
                INSERT INTO user_t (
                    email,
                    name,
                    tos_accepted,
                    password_hash,
                    email_verified_at,
                    tos_version,
                    tos_accepted_at
                )
                VALUES (
                    :email,
                    :name,
                    :tosAccepted,
                    :passwordHash,
                    :emailVerifiedAt,
                    :tosVersion,
                    :tosAcceptedAt
                )
            """,
            mapOf(
                "email" to normalizeAccountEmail(email),
                "name" to name,
                "tosAccepted" to tosAccepted,
                "passwordHash" to bcryptHasher.hash(
                    10,
                    passwordText.toByteArray(Charsets.UTF_8)
                ),
                "emailVerifiedAt" to emailVerifiedAt?.toTimestamp(),
                "tosVersion" to tosVersion,
                "tosAcceptedAt" to tosAcceptedAt?.toTimestamp()
            )
        )
    )

    return userId!!
}

private fun ZonedDateTime.toTimestamp() =
    Timestamp.from(toInstant())

fun getRandomBytesHex(length: Int) =
    ByteArray(length)
        .also { SecureRandom().nextBytes(it) }
        .let(::hex)

fun passwordToHash(password: String) =
    hex(
        bcryptHasher.hash(
        12,
        password.toByteArray(Charsets.UTF_8)
    )
)

data class UserSession(
    val userId: Long,
    val sessionVersion: Long = 0
) : Principal

fun isValidUserSession(session: UserSession, user: User?): Boolean =
    user != null &&
        user.emailVerifiedAt != null &&
        user.sessionVersion == session.sessionVersion

fun rememberMeValidationPassword(user: User): String =
    user.passwordHash
        ?.let { String(it.array(), Charsets.UTF_8) }
        ?: error("User ${user.id} has no password hash")
