package io.github.kperczynski.infra.oidc

import io.github.ktor_batterypack.core.ktor.KtorExceptionHandler
import io.github.ktor_batterypack.core.problemdetail.ProblemDetail
import io.ktor.http.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(IdpHttpClientExceptionHandler::class.java)

@Singleton
class IdpHttpClientExceptionHandler : KtorExceptionHandler {

    override fun register(it: StatusPagesConfig) {
        it.exception<IdpHttpClientException> { call, cause ->
            log.warn("Identity provider call failed for {}: {}", call.request.uri, cause.message, cause)
            call.respond(
                HttpStatusCode.Unauthorized,
                ProblemDetail(
                    type = "ACCESS_TOKEN_INVALID",
                    title = "Unauthorized",
                    status = 401,
                    detail = "Authentication with the identity provider failed",
                    instance = call.request.uri
                )
            )
        }
    }
}
