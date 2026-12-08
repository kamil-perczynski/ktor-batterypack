package io.github.ktor_batterypack.redis

import io.github.ktor_batterypack.core.Closer
import io.github.ktor_batterypack.redis_stream.bgloops.RedisStreamAutoclaimLoop
import io.github.ktor_batterypack.redis_stream.bgloops.RedisStreamFetchingLoop
import io.github.ktor_batterypack.redis_stream.bgloops.StreamMessageProcessor
import io.github.ktor_batterypack.redis_stream.monitoring.RedisStreamConsumerLagMonitorLoop
import io.github.ktor_batterypack.redis_stream.monitoring.RedisStreamMetrics
import io.github.ktor_batterypack.redis.testing.MsgCapturingRedisListener
import io.github.ktor_batterypack.redis.testing.RedisBatteryIT
import io.github.ktor_batterypack.redis_stream.FetcherProps
import io.github.ktor_batterypack.redis_stream.RedisStreamFetcher
import io.github.ktor_batterypack.redis_stream.RedisStreamProps
import io.lettuce.core.Consumer
import io.lettuce.core.RedisClient
import io.lettuce.core.XGroupCreateArgs
import io.lettuce.core.XReadArgs
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.ktor.plugin.koin
import java.util.UUID
import kotlin.collections.map
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RedisStreamFetcherBatteryIT : RedisBatteryIT() {

    private val redisClient: RedisClient = application.koin().get()

    private val connection = redisClient.connect()
    private val async get() = connection.async()

    private val closer = Closer()

    private val metrics = RedisStreamMetrics(SimpleMeterRegistry())
    private val redisProps = RedisProps(
        streams = RedisStreamProps(
            fetcher = FetcherProps(
                fetchingTimeout = 100,
                fetchingCount = 10,
                autoclaimIntervalMs = 100,
                autoclaimMinIdleMs = 200,
                autoclaimCount = 10,
                lagCheckIntervalMs = 1000,
                consumerGroup = "RedisStreamFetcherBatteryIT"
            )
        ),
    )
    private val messageProcessor = StreamMessageProcessor(metrics)
    private val redisStreamFetchingLoop =
        RedisStreamFetchingLoop(redisClient, messageProcessor, metrics, redisProps)
    private val redisStreamAutoclaimLoop =
        RedisStreamAutoclaimLoop(redisClient, messageProcessor, metrics, redisProps)
    private val redisStreamConsumerLagMonitorLoop =
        RedisStreamConsumerLagMonitorLoop(redisClient, metrics, redisProps)

    @BeforeEach
    fun setUp() {
        closer.add { connection.close() }
    }

    @AfterEach
    fun tearDown() {
        closer.close()
    }

    @Test
    fun `should autoclaim messages from dead consumers`() = runBlocking {
        // given: a stream with a message claimed by a dead consumer
        val stream = "test-autoclaim-${UUID.randomUUID()}"
        val group = "test-autoclaim-group"
        val payload = "test-payload-${UUID.randomUUID()}"

        async.xadd(stream, mapOf("_p" to payload)).await()
        async
            .xgroupCreate(
                XReadArgs.StreamOffset.from(stream, "0"),
                group,
                XGroupCreateArgs().mkstream(true)
            )
            .await()

        val deadConsumer = Consumer.from(group, "dead-consumer")
        val claimed = async
            .xreadgroup(
                deadConsumer,
                XReadArgs.StreamOffset.from(stream, ">")
            )
            .await()

        assertThat(claimed).hasSize(1)
        assertThat(claimed[0].body["_p"]).isEqualTo(payload)

        // when: a new fetcher starts with autoclaim enabled
        val listener = MsgCapturingRedisListener(stream)

        val fetcher = RedisStreamFetcher(
            consumerId = "reclaimer",
            redisClient = redisClient,
            consumerGroup = group,
            autoclaimMinIdleMs = 200,
            loops = listOf(
                redisStreamFetchingLoop,
                redisStreamAutoclaimLoop,
                redisStreamConsumerLagMonitorLoop
            ),
            listeners = listOf(listener),
        )
        closer.add { fetcher.close() }

        fetcher.onInit()

        // then: the message is reclaimed and delivered
        awaitUntil(5.seconds) { listener.payloads.isNotEmpty() }
        assertThat(listener.payloads.map { it.payload })
            .containsExactly(payload)
        Unit
    }

    @Test
    fun `should reclaim more than autoclaimCount messages in one autoclaim pass`() = runBlocking {
        // given: a dead consumer holding more pending messages than one XAUTOCLAIM call returns
        val stream = "test-autoclaim-drain-${UUID.randomUUID()}"
        val group = "test-autoclaim-drain-group"
        val payloads = (1..25).map { "payload-$it" }

        async.xgroupCreate(
            XReadArgs.StreamOffset.from(stream, "0"),
            group,
            XGroupCreateArgs().mkstream(true)
        ).await()
        payloads.forEach { async.xadd(stream, mapOf("_p" to it)).await() }

        val claimed = async
            .xreadgroup(
                Consumer.from(group, "dead-consumer"),
                XReadArgs.StreamOffset.from(stream, ">")
            )
            .await()
        assertThat(claimed).hasSize(25)

        val drainProps = RedisProps(
            streams = RedisStreamProps(
                fetcher = FetcherProps(
                    fetchingTimeout = 100,
                    fetchingCount = 10,
                    autoclaimIntervalMs = 2000,
                    autoclaimMinIdleMs = 200,
                    autoclaimCount = 10,
                    lagCheckIntervalMs = 1000,
                )
            ),
        )

        // when: a new fetcher starts and runs its first autoclaim pass
        val listener = MsgCapturingRedisListener(stream)
        val fetcher = RedisStreamFetcher(
            consumerId = "drainer",
            redisClient = redisClient,
            consumerGroup = group,
            autoclaimMinIdleMs = 200,
            loops = listOf(
                RedisStreamFetchingLoop(redisClient, messageProcessor, metrics, drainProps),
                RedisStreamAutoclaimLoop(redisClient, messageProcessor, metrics, drainProps),
            ),
            listeners = listOf(listener),
        )
        closer.add { fetcher.close() }

        fetcher.onInit()

        // then: all messages are reclaimed before a second pass could run
        awaitUntil(3500.milliseconds) { listener.payloads.size == payloads.size }
        assertThat(listener.payloads.map { it.payload }).containsExactlyInAnyOrderElementsOf(payloads)
        Unit
    }

    @Test
    fun `should cleanup inactive consumers on init`() = runBlocking {
        // given: a stream with an old inactive consumer
        val stream = "test-cleanup-${UUID.randomUUID()}"
        val group = "test-cleanup-group"

        async.xadd(stream, mapOf("_p" to "dummy")).await()
        async.xgroupCreate(
            XReadArgs.StreamOffset.from(stream, "0"),
            group,
            XGroupCreateArgs().mkstream(true)
        ).await()

        async.xgroupCreateconsumer(stream, Consumer.from(group, "old-consumer")).await()

        // when: a new fetcher starts up
        val fetcher = RedisStreamFetcher(
            consumerId = "new-consumer",
            redisClient = redisClient,
            consumerGroup = group,
            autoclaimMinIdleMs = 200,
            loops = listOf(
                redisStreamFetchingLoop,
                redisStreamAutoclaimLoop,
                redisStreamConsumerLagMonitorLoop
            ),
            listeners = listOf(MsgCapturingRedisListener(stream)),
        )
        closer.add { fetcher.close() }
        fetcher.onInit()

        // then: the old consumer is removed from the group
        val raw = async.xinfoConsumers(stream, group).await() as List<*>
        val consumerNames = raw.mapNotNull { (it as? Map<*, *>)?.get("name") as? String }
        assertThat(consumerNames).doesNotContain("old-consumer")

        Unit
    }

    private suspend fun awaitUntil(timeout: Duration, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeout.inWholeNanoseconds
        while (!condition()) {
            if (System.nanoTime() > deadline) {
                throw AssertionError("Condition not met within $timeout")
            }
            delay(50.milliseconds)
        }
    }

}
