package io.github.kperczynski.controllers

import io.github.kperczynski.infra.KtorBatteriesIT
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin
import tools.jackson.databind.json.JsonMapper

class OidcControllerIT : KtorBatteriesIT() {

    private val jsonMapper: JsonMapper = application.koin().get()

    @Test
    fun `should answer 501 problem detail for unimplemented auth operations`() = runTest {
        val response = httpClient.get("/auth/auth-init")

        assertThat(response.status).isEqualTo(HttpStatusCode.NotImplemented)
        assertThat(jsonMapper.readTree(response.bodyAsText())).isEqualTo(
            jsonMapper.readTree(
                """
                {
                  "type": "NOT_IMPLEMENTED",
                  "title": "Not Implemented",
                  "status": 501,
                  "detail": "This operation is not implemented in the example application",
                  "instance": "/auth/auth-init"
                }
                """
            )
        )
    }

    @Test
    fun `should refresh only via POST`() = runTest {
        val getResponse = httpClient.get("/auth/refresh-auth")
        val postResponse = httpClient.post("/auth/refresh-auth")

        assertThat(getResponse.status).isEqualTo(HttpStatusCode.MethodNotAllowed)
        assertThat(postResponse.status).isEqualTo(HttpStatusCode.UnprocessableEntity)
        assertThat(jsonMapper.readTree(postResponse.bodyAsText())["type"].asString()).isEqualTo("REFRESH_TOKEN_MISSING")
    }
}
