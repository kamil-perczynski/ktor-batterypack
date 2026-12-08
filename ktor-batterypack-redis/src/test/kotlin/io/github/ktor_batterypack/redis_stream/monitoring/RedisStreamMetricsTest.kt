package io.github.ktor_batterypack.redis_stream.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class RedisStreamMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = RedisStreamMetrics(registry)

    @Test
    fun `should update stream info gauges on every sample`() {
        metrics.recordStreamInfo("billing", listOf(consumer("billing", "billing-1", pending = 0, idle = 100)))
        metrics.recordStreamInfo("billing", listOf(consumer("billing", "billing-1", pending = 7, idle = 4500)))

        assertThat(gauge("billing-1", "pending")).isEqualTo(7.0)
        assertThat(gauge("billing-1", "idle")).isEqualTo(4500.0)
    }

    @Test
    fun `should keep stream info of other consumer groups`() {
        metrics.recordStreamInfo("billing", listOf(consumer("billing", "billing-1", pending = 1, idle = 10)))
        metrics.recordStreamInfo("audit", listOf(consumer("audit", "audit-1", pending = 2, idle = 20)))
        metrics.recordStreamInfo("billing", listOf(consumer("billing", "billing-1", pending = 3, idle = 30)))

        assertThat(gauge("billing-1", "pending")).isEqualTo(3.0)
        assertThat(gauge("audit-1", "pending")).isEqualTo(2.0)
    }

    @Test
    fun `should remove gauges of consumers that disappeared`() {
        metrics.recordStreamInfo(
            "billing",
            listOf(
                consumer("billing", "billing-1", pending = 1, idle = 10),
                consumer("billing", "billing-2", pending = 2, idle = 20),
            )
        )
        metrics.recordStreamInfo("billing", listOf(consumer("billing", "billing-2", pending = 2, idle = 20)))

        assertThat(registry.find("redis.stream.info").tag("consumer", "billing-1").gauges()).isEmpty()
        assertThat(gauge("billing-2", "pending")).isEqualTo(2.0)
    }

    @Test
    fun `should remove gauges of a consumer group sampled with no consumers`() {
        metrics.recordStreamInfo("billing", listOf(consumer("billing", "billing-1", pending = 1, idle = 10)))
        metrics.recordStreamInfo("billing", emptyList())

        assertThat(registry.find("redis.stream.info").gauges()).isEmpty()
    }

    private fun consumer(group: String, name: String, pending: Long, idle: Long) =
        StreamConsumerMetrics(
            stream = "wallet_events",
            consumerGroup = group,
            consumerId = name,
            pending = pending,
            idle = idle,
            inactive = null
        )

    private fun gauge(consumer: String, type: String): Double =
        registry.get("redis.stream.info")
            .tag("consumer", consumer)
            .tag("type", type)
            .gauge()
            .value()
}
