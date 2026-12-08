package io.github.kperczynski.infra

import io.github.ktor_batterypack.core.ktor.KtorExceptionHandler
import io.github.ktor_batterypack.core.problemdetail.ProblemDetail
import io.ktor.http.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import org.koin.core.annotation.Singleton

@Singleton
class NotImplementedExceptionHandler : KtorExceptionHandler {

    override fun register(it: StatusPagesConfig) {
        it.exception<NotImplementedError> { call, _ ->
            call.respond(
                HttpStatusCode.NotImplemented,
                ProblemDetail(
                    type = "NOT_IMPLEMENTED",
                    title = "Not Implemented",
                    status = 501,
                    detail = "This operation is not implemented in the example application",
                    instance = call.request.uri
                )
            )
        }
    }
}
