package io.github.kperczynski.infra

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.http.content.staticResources
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.webjars.Webjars
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SwaggerUiPageTest {

    @Test
    fun `should resolve every webjar asset referenced by the swagger ui page`() = testApplication {
        install(Webjars)
        routing {
            staticResources(remotePath = "/", basePackage = "static")
        }

        val page = client.get("/swagger-ui.html")
        assertThat(page.status).isEqualTo(HttpStatusCode.OK)

        val assets = Regex("""(?:href|src)="(webjars/[^"]+)"""")
            .findAll(page.bodyAsText())
            .map { it.groupValues[1] }
            .toList()

        assertThat(assets).isNotEmpty
        assertThat(assets).noneMatch { it.contains("swagger-initializer") }
        assets.forEach { asset ->
            assertThat(client.get("/$asset").status)
                .describedAs(asset)
                .isEqualTo(HttpStatusCode.OK)
        }
    }

    @Test
    fun `should serve the api spec the swagger ui page loads`() = testApplication {
        routing {
            staticResources(remotePath = "/", basePackage = "static")
        }

        val spec = client.get("/schema/api.yaml")

        assertThat(spec.status).isEqualTo(HttpStatusCode.OK)
        assertThat(spec.bodyAsText()).contains("CookieAuth").doesNotContain("BearerAuth")
    }
}
