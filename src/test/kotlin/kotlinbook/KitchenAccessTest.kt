package kotlinbook

import kotlinbook.util.testAppConfig
import kotlinbook.web.canAccessKitchen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KitchenAccessTest {
    @Test
    fun parsesWhitelistCaseInsensitively() {
        val whitelist = parseKitchenWhitelist(
            " Kitchen@Example.com , SECOND@example.com "
        )

        assertEquals(
            setOf("kitchen@example.com", "second@example.com"),
            whitelist
        )
        assertTrue(
            testAppConfig.copy(kitchenWhitelist = whitelist)
                .canAccessKitchen("Kitchen@Example.com")
        )
    }

    @Test
    fun emptyWhitelistDeniesEveryone() {
        val config = testAppConfig.copy(kitchenWhitelist = emptySet())

        assertFalse(config.canAccessKitchen("kitchen@example.com"))
    }
}
