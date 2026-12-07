package kotlinbook.db

import kotlinbook.domain.EmailVerificationToken
import kotlinbook.domain.User
import kotlinbook.normalizeAccountEmail
import kotliquery.Session
import kotliquery.queryOf
import java.time.ZonedDateTime

fun findUserByEmail(dbSess: Session, email: String): User? =
    dbSess
        .single(
            queryOf(
                "SELECT * FROM user_t WHERE email = ?",
                normalizeAccountEmail(email)
            ),
            ::mapFromRow
        )
        ?.let(User::fromRow)

fun insertEmailVerificationToken(
    dbSess: Session,
    userId: Long,
    tokenHash: String,
    createdAt: ZonedDateTime,
    expiresAt: ZonedDateTime
): Long =
    dbSess.updateAndReturnGeneratedKey(
        queryOf(
            """
                INSERT INTO email_verification_token_t (
                    user_id,
                    token_hash,
                    created_at,
                    expires_at
                )
                VALUES (?, ?, ?, ?)
            """,
            userId,
            tokenHash,
            createdAt,
            expiresAt
        )
    )!!

fun latestEmailVerificationTokenCreatedAt(
    dbSess: Session,
    userId: Long
): ZonedDateTime? =
    dbSess
        .single(
            queryOf(
                """
                    SELECT * FROM email_verification_token_t
                    WHERE user_id = ?
                    ORDER BY created_at DESC, id DESC
                    LIMIT 1
                """,
                userId
            ),
            ::mapFromRow
        )
        ?.let(EmailVerificationToken::fromRow)
        ?.createdAt

fun deleteExpiredEmailVerificationTokens(
    dbSess: Session,
    now: ZonedDateTime
): Int =
    dbSess.update(
        queryOf(
            "DELETE FROM email_verification_token_t WHERE expires_at <= ?",
            now
        )
    )

fun findEmailVerificationTokenByHash(
    dbSess: Session,
    tokenHash: String
): EmailVerificationToken? =
    dbSess
        .single(
            queryOf(
                "SELECT * FROM email_verification_token_t WHERE token_hash = ? FOR UPDATE",
                tokenHash
            ),
            ::mapFromRow
        )
        ?.let(EmailVerificationToken::fromRow)

fun deleteEmailVerificationTokensForUser(
    dbSess: Session,
    userId: Long
): Int =
    dbSess.update(
        queryOf(
            "DELETE FROM email_verification_token_t WHERE user_id = ?",
            userId
        )
    )

fun markUserEmailVerified(
    dbSess: Session,
    userId: Long,
    verifiedAt: ZonedDateTime
): Int =
    dbSess.update(
        queryOf(
            """
                UPDATE user_t
                SET email_verified_at = ?
                WHERE id = ? AND email_verified_at IS NULL
            """,
            verifiedAt,
            userId
        )
    )
