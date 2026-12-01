package kotlinbook

import com.typesafe.config.ConfigFactory

data class WebappConfig(
    val httpPort: Int,
    val projectRoot: String,
    val dbUser: String,
    val dbPassword: String,
    val dbUrl: String,
    val useFileSystemAssets: Boolean,
    val useSecureCookie: Boolean,
    val cookieEncryptionKey: String,
    val cookieSigningKey: String,
    val rememberMeKey: String,
    val kitchenWhitelist: Set<String>
)

fun parseKitchenWhitelist(raw: String): Set<String> =
    raw.split(",")
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

fun createAppConfig(env: String) =
    ConfigFactory
        .parseResources("app-${env}.conf")
        .withFallback(ConfigFactory.parseResources("app.conf"))
        .resolve()
        .let {
            WebappConfig(
                httpPort = it.getInt("httpPort"),
                projectRoot = it.getString("projectRoot"),
                dbUser = it.getString("dbUser"),
                dbPassword = it.getString("dbPassword"),
                dbUrl = it.getString("dbUrl"),
                useFileSystemAssets = it.getBoolean("useFileSystemAssets"),
                useSecureCookie = it.getBoolean("useSecureCookie"),
                cookieEncryptionKey = it.getString("cookieEncryptionKey"),
                cookieSigningKey = it.getString("cookieSigningKey"),
                rememberMeKey = it.getString("rememberMeKey"),
                kitchenWhitelist = parseKitchenWhitelist(
                    it.getString("kitchenWhitelist")
                )
            )
        }

