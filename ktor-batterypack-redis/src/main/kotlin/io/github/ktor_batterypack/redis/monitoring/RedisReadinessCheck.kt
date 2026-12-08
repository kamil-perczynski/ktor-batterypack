package io.github.ktor_batterypack.redis.monitoring

import io.github.ktor_batterypack.core.health.HealthCheckResult
import io.github.ktor_batterypack.core.health.HealthStatus
import io.github.ktor_batterypack.core.health.ReadinessCheck
import io.lettuce.core.ExperimentalLettuceCoroutinesApi
import io.lettuce.core.RedisClient
import io.lettuce.core.api.coroutines
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger(RedisReadinessCheck::class.java)

@OptIn(ExperimentalLettuceCoroutinesApi::class)
class RedisReadinessCheck(private val redisClient: RedisClient) : ReadinessCheck {

    override suspend fun check(): HealthCheckResult {
        val status = try {
            withContext(Dispatchers.IO) { redisClient.connect() }.use { connection ->
                if (connection.coroutines().ping() == "PONG") HealthStatus.UP else HealthStatus.DOWN
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Redis readiness check failed: {}", e.message)
            HealthStatus.DOWN
        }

        return HealthCheckResult(
            name = "redis",
            status = status
        )
    }

}
