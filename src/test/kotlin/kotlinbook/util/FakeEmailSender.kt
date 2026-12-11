package kotlinbook.util

import kotlinbook.account.AccountEmail
import kotlinbook.account.EmailSender
import java.util.concurrent.CopyOnWriteArrayList

class FakeEmailSender : EmailSender {
    val messages = CopyOnWriteArrayList<AccountEmail>()

    @Volatile
    var failure: Exception? = null

    override fun send(message: AccountEmail) {
        messages.add(message)
        failure?.let { throw it }
    }

    fun rawTokens(): List<String> =
        messages.mapNotNull { RawTokenRegex.find(it.text)?.groupValues?.get(1) }

    fun clear() {
        messages.clear()
    }

    private companion object {
        private val RawTokenRegex = Regex("#token=(\\S+)")
    }
}
