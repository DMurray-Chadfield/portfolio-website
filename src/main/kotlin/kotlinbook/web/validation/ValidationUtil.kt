package kotlinbook.web.validation

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import kotlinbook.normalizeAccountEmail

private val EmailShape = Regex("^[^@\\s]+@([^.@\\s]+\\.)+[^.@\\s]+$")

fun validateEmail(email: Any?): Either<ValidationError, String> {
    if (email !is String) {
        return ValidationError("E-mail must be set").left()
    }

    val normalized = normalizeAccountEmail(email)

    if (normalized.length > 255) {
        return ValidationError("E-mail must be at most 255 characters").left()
    }

    if (!EmailShape.matches(normalized)) {
        return ValidationError("Invalid e-mail").left()
    }

    return normalized.right()
}

fun validatePassword(password: Any?): Either<ValidationError, String> {
    if (password !is String) {
        return ValidationError("Password must be set").left()
    }

    if (password.isBlank()) {
        return ValidationError("Password must not be blank").left()
    }

    if (password == "1234") {
        return ValidationError("Insecure password").left()
    }

    val size = password.toByteArray(Charsets.UTF_8).size
    if (size < 8 || size > 72) {
        return ValidationError("Password must be 8 to 72 bytes").left()
    }

    return password.right()
}

fun validateName(name: Any?): Either<ValidationError, String?> {
    if (name == null) {
        return null.right()
    }

    if (name !is String) {
        return ValidationError("Name must be text").left()
    }

    if (name.isBlank()) {
        return null.right()
    }

    if (name.length > 255) {
        return ValidationError("Name must be at most 255 characters").left()
    }

    return name.right()
}

fun validateTosAccepted(tosAccepted: Any?): Either<ValidationError, Boolean> {
    if (tosAccepted != true) {
        return ValidationError("Terms of service must be accepted").left()
    }

    return true.right()
}
