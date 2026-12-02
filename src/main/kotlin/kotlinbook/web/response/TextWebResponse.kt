package kotlinbook.web.response

import io.ktor.http.ContentType
import kotlinbook.web.response.WebResponse

data class TextWebResponse(
    val body: String,
    override val statusCode: Int = 200,
    override val headers : Map<String, List<String>> = mapOf(),
    val contentType: ContentType = ContentType.Text.Plain
) : WebResponse() {
    override fun copyResponse(
        statusCode: Int,
        headers: Map<String, List<String>>
    ): WebResponse = copy(
        body = body,
        statusCode = statusCode,
        headers = headers,
        contentType = contentType
    )
}
