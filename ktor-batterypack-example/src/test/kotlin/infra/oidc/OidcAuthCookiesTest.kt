package io.github.kperczynski.infra.oidc

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parseServerSetCookieHeader
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class OidcAuthCookiesTest {

    private val props = OidcProps(
        issuer = "https://idp.test",
        clientId = "client",
        clientSecret = "secret",
        baseUrl = "https://idp.test",
    )
    private val authCookies = OidcAuthCookies(props)

    @Test
    fun `should give the refresh cookie its own lifetime`() = cookieTest {
        val cookies = client.get("/login?refresh=refresh-token").setCookies()

        assertThat(cookies.getValue("access_token").maxAge).isEqualTo(3600)
        assertThat(cookies.getValue("refresh_token").maxAge).isEqualTo(2592000)
    }

    @Test
    fun `should keep the refresh cookie when no new refresh token arrives`() = cookieTest {
        val cookies = client.get("/login").setCookies()

        assertThat(cookies.keys).containsExactly("access_token")
    }

    @Test
    fun `should mark cookies Secure when the proxy forwarded https`() = cookieTest {
        val cookies = client.get("/login?refresh=refresh-token") {
            header(HttpHeaders.XForwardedProto, "https")
        }.setCookies()

        assertThat(cookies.values).allSatisfy { assertThat(it.secure).isTrue() }
    }

    @Test
    fun `should not mark cookies Secure on plain http`() = cookieTest {
        val cookies = client.get("/login?refresh=refresh-token").setCookies()

        assertThat(cookies.values).allSatisfy { assertThat(it.secure).isFalse() }
    }

    private fun cookieTest(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        install(XForwardedHeaders) {
            useLastProxy()
        }
        routing {
            get("/login") {
                authCookies.write(call, "access-token", 3600, call.request.queryParameters["refresh"])
                call.respond(HttpStatusCode.NoContent)
            }
        }
        block()
    }

    private fun HttpResponse.setCookies(): Map<String, Cookie> =
        headers.getAll(HttpHeaders.SetCookie).orEmpty()
            .map { parseServerSetCookieHeader(it) }
            .associateBy { it.name }
}
