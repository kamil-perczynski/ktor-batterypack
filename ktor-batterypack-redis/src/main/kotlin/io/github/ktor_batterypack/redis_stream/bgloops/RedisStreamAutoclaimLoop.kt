package io.github.ktor_batterypack.redis_stream.bgloops

import io.github.ktor_batterypack.redis.RedisProps
import io.github.ktor_batterypack.redis_stream.LoopHandle
import io.github.ktor_batterypack.redis_stream.RedisStreamListener
import io.github.ktor_batterypack.redis_stream.RedisStreamsBackgroundLoop
import io.github.ktor_batterypack.redis_stream.monitoring.RedisStreamMetrics
import io.lettuce.core.Consumer
import io.lettuce.core.RedisClient
import io.lettuce.core.XAutoClaimArgs
import io.lettuce.core.api.StatefulRedisConnection
import io.lettuce.core.models.stream.ClaimedMessages
import kotlinx.coroutines.*
import kotlinx.coroutines.future.await
import org.koin.core.annotation.Provided
import org.koin.core.annotation.Singleton
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.milliseconds

private val log = LoggerFactory.getLogger(RedisStreamAutoclaimLoop::class.java)

/**
 * Background loop that periodically runs XAUTOCLAIM to claim pending messages that have been idle for too long.
 * This helps ensure that messages are not stuck indefinitely if a consumer crashes while processing them.
 */
@Singleton
class RedisStreamAutoclaimLoop(
    private val redisClient: RedisClient,
    private val messageProcessor: StreamMessageProcessor,
    private val metrics: RedisStreamMetrics,
    @Provided private val redisProps: RedisProps,
) : RedisStreamsBackgroundLoop {

    override fun start(
        fetcherId: String,
        listeners: Map<String, RedisStreamListener>,
        consumerGroup: String,
    ): LoopHandle {
        val connection = ReconnectingRedisConnection(redisClient, "autoclaim", metrics)
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + CoroutineName("Autoclaim"))

        val autoclaimIntervalMs = redisProps.streams.fetcher.autoclaimIntervalMs
        val autoclaimMinIdleMs = redisProps.streams.fetcher.autoclaimMinIdleMs
        val autoclaimCount = redisProps.streams.fetcher.autoclaimCount
        val streams = listeners.keys.toList()
        val consumer = Consumer.from(consumerGroup, fetcherId)

        val job = scope.launch {
            while (isActive) {
                delay(autoclaimIntervalMs.milliseconds)

                for (stream in streams) {
                    try {
                        connection.execute { conn ->
                            autoclaimStream(
                                stream = stream,
                                consumer = consumer,
                                consumerGroup = consumerGroup,
                                autoclaimMinIdleMs = autoclaimMinIdleMs,
                                autoclaimCount = autoclaimCount,
                                listeners = listeners,
                                connection = conn
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log.error("Redis autoclaim failed for stream {}: {}", stream, e.message, e)
                    }
                }
            }
        }

        return object : LoopHandle {
            override fun close() {
                runBlocking {
                    scope.cancel()
                    scope.coroutineContext.job.join()
                }
                connection.close()
            }
        }
    }

    private suspend fun autoclaimStream(
        stream: String,
        consumer: Consumer<String>,
        consumerGroup: String,
        autoclaimMinIdleMs: Long,
        autoclaimCount: Long,
        listeners: Map<String, RedisStreamListener>,
        connection: StatefulRedisConnection<String, String>,
    ) {
        var startId = "0-0"
        do {
            val args = XAutoClaimArgs<String>()
                .consumer(consumer)
                .minIdleTime(autoclaimMinIdleMs)
                .startId(startId)
                .count(autoclaimCount)

            val result: ClaimedMessages<String, String> = connection
                .async()
                .xautoclaim(stream, args)
                .await()

            val messages = result.messages
            if (messages.isNotEmpty()) {
                log.info("Reclaiming {} pending message(s) from stream {}", messages.size, stream)
                metrics.recordAutoclaimReclaimed(stream, messages.size)

                messageProcessor.processMessages(
                    messages = messages,
                    listeners = listeners,
                    consumerGroup = consumerGroup,
                    connection = connection
                )
            }

            startId = result.id ?: "0-0"
        } while (startId != "0-0")
    }
}
