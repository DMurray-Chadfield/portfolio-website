package kotlinbook.account

import kotlinbook.WebappConfig
import kotlinbook.bcryptHasher
import kotlinbook.createUser
import kotlinbook.db.deleteEmailVerificationTokensForUser
import kotlinbook.db.deleteExpiredEmailVerificationTokens
import kotlinbook.db.deleteExpiredPasswordResetTokens
import kotlinbook.db.deletePasswordResetTokensForUser
import kotlinbook.db.findEmailVerificationTokenByHash
import kotlinbook.db.findPasswordResetTokenByHash
import kotlinbook.db.findUserByEmail
import kotlinbook.db.insertEmailVerificationToken
import kotlinbook.db.insertPasswordResetToken
import kotlinbook.db.latestEmailVerificationTokenCreatedAt
import kotlinbook.db.latestPasswordResetTokenCreatedAt
import kotlinbook.db.markUserEmailVerified
import kotlinbook.db.updatePasswordAndIncrementSessionVersion
import kotlinbook.domain.ResetPasswordResult
import kotlinbook.domain.SignupInput
import kotlinbook.domain.SignupResult
import kotlinbook.domain.User
import kotlinbook.domain.VerifyEmailResult
import kotlinbook.getRandomBytesHex
import kotlinbook.web.validation.validateEmail
import kotlinbook.web.validation.validateName
import kotlinbook.web.validation.validatePassword
import kotlinbook.web.validation.validateTosAccepted
import kotliquery.TransactionalSession
import kotliquery.sessionOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.sql.SQLException
import java.time.Clock
import java.time.ZonedDateTime
import javax.sql.DataSource

private const val VerificationTokenLifetimeHours = 24L
private const val PasswordResetTokenLifetimeHours = 1L
private const val ResendCooldownSeconds = 60L

class AccountService(
    private val dataSource: DataSource,
    private val emailSender: EmailSender,
    private val config: WebappConfig,
    private val clock: Clock = Clock.systemUTC(),
    private val tokenGenerator: () -> String = { getRandomBytesHex(32) }
) {
    suspend fun signup(input: SignupInput): SignupResult {
        val email = validateEmail(input.email).fold(
            { return SignupResult.Invalid(it.error) },
            { it }
        )
        val password = validatePassword(input.password).fold(
            { return SignupResult.Invalid(it.error) },
            { it }
        )
        val name = validateName(input.name).fold(
            { return SignupResult.Invalid(it.error) },
            { it }
        )
        validateTosAccepted(input.tosAccepted).fold(
            { return SignupResult.Invalid(it.error) },
            { it }
        )

        when (val account = createAccount(email, password, name)) {
            is SignupOutcome.Created ->
                sendVerificationEmail(account.email, account.rawToken)
            is SignupOutcome.Existing ->
                deliverAccountEmail(account.user)
        }

        return SignupResult.Accepted
    }

    suspend fun verifyEmail(rawToken: String): VerifyEmailResult {
        if (!VerificationTokenRegex.matches(rawToken)) {
            return VerifyEmailResult.InvalidOrExpired
        }
        val tokenHash = hashVerificationToken(rawToken)
        val now = ZonedDateTime.now(clock)
        return withContext(Dispatchers.IO) {
            sessionOf(dataSource).use { dbSess ->
                dbSess.transaction { tx ->
                    val token = findEmailVerificationTokenByHash(tx, tokenHash)
                        ?: return@transaction VerifyEmailResult.InvalidOrExpired
                    if (!token.expiresAt.isAfter(now)) {
                        deleteExpiredEmailVerificationTokens(tx, now)
                        return@transaction VerifyEmailResult.InvalidOrExpired
                    }
                    val marked = markUserEmailVerified(tx, token.userId, now)
                    deleteEmailVerificationTokensForUser(tx, token.userId)
                    if (marked == 1) {
                        VerifyEmailResult.Verified
                    } else {
                        VerifyEmailResult.InvalidOrExpired
                    }
                }
            }
        }
    }

    suspend fun resendVerification(email: String) {
        val user = withContext(Dispatchers.IO) {
            sessionOf(dataSource).use { dbSess ->
                findUserByEmail(dbSess, email)
            }
        } ?: return
        if (user.emailVerifiedAt != null) {
            return
        }
        deliverVerification(user, respectCooldown = true)
    }

    suspend fun requestPasswordReset(email: String) {
        val now = ZonedDateTime.now(clock)
        val outcome = withContext(Dispatchers.IO) {
            sessionOf(dataSource, returnGeneratedKey = true).use { dbSess ->
                dbSess.transaction { tx ->
                    val user = findUserByEmail(tx, email)
                        ?: return@transaction ResetRequestOutcome.None
                    if (user.emailVerifiedAt == null) {
                        return@transaction ResetRequestOutcome.Unverified(user)
                    }
                    deleteExpiredPasswordResetTokens(tx, now)
                    val userId = requireNotNull(user.id)
                    val latest = latestPasswordResetTokenCreatedAt(tx, userId)
                    if (latest != null &&
                        latest.isAfter(now.minusSeconds(ResendCooldownSeconds))
                    ) {
                        ResetRequestOutcome.None
                    } else {
                        val rawToken = tokenGenerator()
                        insertPasswordResetToken(
                            tx,
                            userId = userId,
                            tokenHash = hashAccountToken(rawToken),
                            createdAt = now,
                            expiresAt = now.plusHours(PasswordResetTokenLifetimeHours)
                        )
                        ResetRequestOutcome.Send(user.email, rawToken)
                    }
                }
            }
        }

        when (outcome) {
            ResetRequestOutcome.None -> Unit
            is ResetRequestOutcome.Unverified ->
                deliverVerification(outcome.user, respectCooldown = true)
            is ResetRequestOutcome.Send ->
                sendPasswordResetEmail(outcome.email, outcome.rawToken)
        }
    }

    suspend fun resetPassword(
        rawToken: String,
        password: String?
    ): ResetPasswordResult {
        val newPassword = validatePassword(password).fold(
            { return ResetPasswordResult.Invalid(it.error) },
            { it }
        )
        if (!ResetTokenRegex.matches(rawToken)) {
            return ResetPasswordResult.InvalidOrExpired
        }
        val tokenHash = hashAccountToken(rawToken)
        val now = ZonedDateTime.now(clock)
        return withContext(Dispatchers.IO) {
            sessionOf(dataSource).use { dbSess ->
                dbSess.transaction { tx ->
                    val token = findPasswordResetTokenByHash(tx, tokenHash)
                        ?: return@transaction ResetPasswordResult.InvalidOrExpired
                    if (!token.expiresAt.isAfter(now)) {
                        deleteExpiredPasswordResetTokens(tx, now)
                        return@transaction ResetPasswordResult.InvalidOrExpired
                    }
                    val passwordHash = bcryptHasher.hash(
                        10,
                        newPassword.toByteArray(Charsets.UTF_8)
                    )
                    val updated =
                        updatePasswordAndIncrementSessionVersion(
                            tx,
                            token.userId,
                            passwordHash,
                            now
                        )
                    deletePasswordResetTokensForUser(tx, token.userId)
                    if (updated == 1) {
                        ResetPasswordResult.Reset
                    } else {
                        ResetPasswordResult.InvalidOrExpired
                    }
                }
            }
        }
    }

    internal suspend fun deliverVerification(
        user: User,
        respectCooldown: Boolean
    ) {
        val userId = requireNotNull(user.id)
        val now = ZonedDateTime.now(clock)
        val rawToken = withContext(Dispatchers.IO) {
            sessionOf(dataSource, returnGeneratedKey = true).use { dbSess ->
                dbSess.transaction { tx ->
                    deleteExpiredEmailVerificationTokens(tx, now)
                    val latest = latestEmailVerificationTokenCreatedAt(tx, userId)
                    if (respectCooldown && latest != null &&
                        latest.isAfter(now.minusSeconds(ResendCooldownSeconds))
                    ) {
                        null
                    } else {
                        val raw = tokenGenerator()
                        insertVerificationToken(tx, userId, raw, now)
                        raw
                    }
                }
            }
        } ?: return

        sendVerificationEmail(user.email, rawToken)
    }

    private suspend fun createAccount(
        email: String,
        password: String,
        name: String?
    ): SignupOutcome = withContext(Dispatchers.IO) {
        val now = ZonedDateTime.now(clock)
        try {
            sessionOf(dataSource, returnGeneratedKey = true).use { dbSess ->
                dbSess.transaction { tx ->
                    deleteExpiredEmailVerificationTokens(tx, now)
                    val existing = findUserByEmail(tx, email)
                    if (existing != null) {
                        SignupOutcome.Existing(existing)
                    } else {
                        val rawToken = tokenGenerator()
                        val userId = createUser(
                            tx,
                            email = email,
                            name = name,
                            passwordText = password,
                            tosAccepted = true,
                            tosVersion = config.termsVersion,
                            tosAcceptedAt = now
                        )
                        insertVerificationToken(tx, userId, rawToken, now)
                        SignupOutcome.Created(email, rawToken)
                    }
                }
            }
        } catch (e: SQLException) {
            val existing = sessionOf(dataSource).use {
                findUserByEmail(it, email)
            }
            if (existing == null || !isUniqueConstraintViolation(e)) {
                throw e
            }
            SignupOutcome.Existing(existing)
        }
    }

    internal suspend fun deliverAccountEmail(user: User) {
        if (user.emailVerifiedAt != null) {
            sendAccountExistsEmail(user.email)
        } else {
            deliverVerification(user, respectCooldown = true)
        }
    }

    private fun insertVerificationToken(
        tx: TransactionalSession,
        userId: Long,
        rawToken: String,
        now: ZonedDateTime
    ) {
        insertEmailVerificationToken(
            tx,
            userId = userId,
            tokenHash = hashVerificationToken(rawToken),
            createdAt = now,
            expiresAt = now.plusHours(VerificationTokenLifetimeHours)
        )
    }

    private suspend fun sendVerificationEmail(to: String, rawToken: String) {
        deliverEmail(
            AccountEmail(
                to = to,
                subject = "Verify your account",
                text = """
                    Hello,

                    Please confirm your email address to finish creating your account:

                    ${config.publicBaseUrl}/verify-email#token=$rawToken

                    The link expires 24 hours after it was created.

                    If you did not create this account, you can ignore this message.
                """.trimIndent()
            )
        )
    }

    private suspend fun sendAccountExistsEmail(to: String) {
        deliverEmail(
            AccountEmail(
                to = to,
                subject = "Account already registered",
                text = """
                    Hello,

                    An account is already registered for this email address. You can log in here:

                    ${config.publicBaseUrl}/login

                    If you did not try to sign up, you can ignore this message.
                """.trimIndent()
            )
        )
    }

    private suspend fun sendPasswordResetEmail(to: String, rawToken: String) {
        deliverEmail(
            AccountEmail(
                to = to,
                subject = "Reset your password",
                text = """
                    Hello,

                    We received a request to reset your password. You can choose a new password here:

                    ${config.publicBaseUrl}/reset-password#token=$rawToken

                    The link expires in 1 hour.

                    If you did not request a password reset, you can ignore this message.
                """.trimIndent()
            )
        )
    }

    private suspend fun deliverEmail(message: AccountEmail) {
        try {
            withContext(Dispatchers.IO) {
                emailSender.send(message)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn(
                "Email delivery failed for subject '{}' to '{}': {}",
                message.subject,
                message.to,
                e.javaClass.name
            )
        }
    }

    private companion object {
        private val log = LoggerFactory.getLogger(AccountService::class.java)

        private val VerificationTokenRegex = Regex("[0-9a-f]{64}")
        private val ResetTokenRegex = Regex("[0-9a-f]{64}")

        private fun isUniqueConstraintViolation(t: Throwable): Boolean =
            generateSequence(t) { it.cause }
                .filterIsInstance<SQLException>()
                .any {
                    it.sqlState == "23505" || it.sqlState == "23001" ||
                        it.errorCode == 23505 || it.errorCode == 23001
                }
    }
}

private sealed class SignupOutcome {
    data class Created(val email: String, val rawToken: String) : SignupOutcome()
    data class Existing(val user: User) : SignupOutcome()
}

private sealed class ResetRequestOutcome {
    object None : ResetRequestOutcome()
    data class Unverified(val user: User) : ResetRequestOutcome()
    data class Send(
        val email: String,
        val rawToken: String
    ) : ResetRequestOutcome()
}
