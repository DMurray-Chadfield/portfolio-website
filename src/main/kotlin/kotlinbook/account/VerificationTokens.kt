package kotlinbook.account

import io.ktor.util.hex
import java.security.MessageDigest

fun hashVerificationToken(rawToken: String): String =
    hex(
        MessageDigest.getInstance("SHA-256")
            .digest(rawToken.toByteArray(Charsets.UTF_8))
    )
