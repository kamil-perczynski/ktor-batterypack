package io.github.kperczynski.infra.oidc

import io.github.ktor_batterypack.core.KtorBatterypackCoreModule
import io.github.ktor_batterypack.core.ktor.ContentNegotiationKtorPlugin
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.routing.get
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class IdpHttpClientExceptionHandlerTest {

    private val jsonMapper = KtorBatterypackCoreModule().jsonMapper()
    private val idpErrorBody = """{"error":"invalid_client","error_description":"Client 2srdne4f secret mismatch"}"""

    @Test
    fun `should keep the identity provider response out of the exception message`() = runTest {
        val idpClient = OidcIdpClient(
            props = OidcProps(
                issuer = "https://idp.test",
                clientId = "client",
                clientSecret = "secret",
                baseUrl = "https://idp.test",
            ),
            jsonMapper = jsonMapper,
            httpClient = HttpClient(MockEngine { respond(idpErrorBody, HttpStatusCode.BadRequest) }),
        )

        val error = assertThrows<IdpHttpClientException> { idpClient.refreshTokens("refresh-token") }

        assertThat(error.message).isEqualTo("Failed to refresh tokens: status=400 Bad Request")
    }

    @Test
    fun `should answer 401 with a fixed detail`() = testApplication {
        application {
            ContentNegotiationKtorPlugin(jsonMapper).register(this)
        }
        install(StatusPages) {
            IdpHttpClientExceptionHandler().register(this)
        }
        routing {
            get("/auth/user-info") {
                throw IdpHttpClientException("Failed to parse userinfo response: $idpErrorBody")
            }
        }

        val response = client.get("/auth/user-info")

        assertThat(response.status).isEqualTo(HttpStatusCode.Unauthorized)
        assertThat(jsonMapper.readTree(response.bodyAsText())).isEqualTo(
            jsonMapper.readTree(
                """
                {
                  "type": "ACCESS_TOKEN_INVALID",
                  "title": "Unauthorized",
                  "status": 401,
                  "detail": "Authentication with the identity provider failed",
                  "instance": "/auth/user-info"
                }
                """
            )
        )
    }
}
