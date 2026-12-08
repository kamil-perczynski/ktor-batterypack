package io.github.ktor_batterypack.redis.monitoring

import io.github.ktor_batterypack.core.health.HealthStatus
import io.lettuce.core.RedisClient
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.ServerSocket

class RedisReadinessCheckTest {

    @Test
    fun `should report DOWN when redis is unreachable`() = runBlocking {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val redisClient = RedisClient.create("redis://localhost:$unusedPort")

        try {
            val result = RedisReadinessCheck(redisClient).check()

            assertThat(result.name).isEqualTo("redis")
            assertThat(result.status).isEqualTo(HealthStatus.DOWN)
        } finally {
            redisClient.shutdown()
        }
        Unit
    }
}
