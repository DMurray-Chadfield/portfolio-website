package kotlinbook

import io.ktor.http.ContentType
import kotlinbook.web.response.TextWebResponse
import kotlin.test.assertEquals
import kotlin.test.BeforeTest
import kotlin.test.Test

class WebResponseTest {
    private lateinit var textResponse: TextWebResponse

    @BeforeTest
    fun setUp() {
        textResponse = TextWebResponse("body")
    }

    @Test
    fun testHeaders() {
        textResponse = textResponse.appendHeader("my-header", "value") as TextWebResponse
        textResponse = textResponse.appendHeader("My-Header", "Value") as TextWebResponse

        val newHeaders: Map<String, List<String>> = textResponse.headers()
        assertEquals(mapOf("my-header" to listOf("value", "Value")), newHeaders)
    }

    @Test
    fun defaultContentTypeRemainsPlainText() {
        assertEquals(ContentType.Text.Plain, textResponse.contentType)
        assertEquals("body", textResponse.body)
        assertEquals(200, textResponse.statusCode)
    }

    @Test
    fun explicitContentTypeSurvivesHeaderCopies() {
        val markdown = TextWebResponse(
            body = "# Shopping List",
            contentType = ContentType.parse("text/markdown")
        )

        val copied = markdown.appendHeader("x-test", "value") as TextWebResponse

        assertEquals(ContentType.parse("text/markdown"), copied.contentType)
        assertEquals("# Shopping List", copied.body)
        assertEquals(mapOf("x-test" to listOf("value")), copied.headers())
    }
}
