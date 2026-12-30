package commerce.infrastructure.analytics

import commerce.common.enums.OrderStatus
import commerce.domain.model.OrderModel
import commerce.domain.repository.OrderAnalytics
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import tools.jackson.databind.ObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Lightweight async/best-effort PostHog ingestion client for server-side order events.
 * Uses POST <host>/i/v0/e/ with a short timeout so analytics never slows down checkout.
 */
class PostHogOrderAnalytics(
    private val projectKey: String,
    host: String = DEFAULT_HOST,
    private val objectMapper: ObjectMapper = ObjectMapper(),
    connectTimeout: Duration = Duration.ofSeconds(2),
    private val requestTimeout: Duration = Duration.ofSeconds(3),
    private val async: Boolean = true,
) : OrderAnalytics, DisposableBean {

    private val log = LoggerFactory.getLogger(PostHogOrderAnalytics::class.java)
    private val enabled = projectKey.isNotBlank()
    private val endpoint: URI = URI.create("${host.trimEnd('/')}/i/v0/e/")
    private val httpClient: HttpClient? = if (enabled) {
        HttpClient.newBuilder()
            .connectTimeout(connectTimeout)
            .build()
    } else {
        null
    }
    private val executor: ExecutorService? = if (enabled && async) {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "posthog-analytics").apply { isDaemon = true }
        }
    } else {
        null
    }

    override fun trackOrderCreated(order: OrderModel) {
        if (!enabled) return
        val itemsCount = order.items.sumOf { it.quantity }
        val properties = linkedMapOf<String, Any>(
            "order_id" to order.id.toString(),
            "total_amount" to order.totalAmount,
            "items_count" to itemsCount,
            "seller_id" to order.sellerId.toString(),
            "\$insert_id" to "order_created:${order.id}",
        )
        send(
            event = "order_created",
            distinctId = order.buyerId.toString(),
            properties = properties,
        )
    }

    override fun trackOrderStatusChanged(order: OrderModel, previousStatus: OrderStatus) {
        if (!enabled) return
        val properties = linkedMapOf<String, Any>(
            "order_id" to order.id.toString(),
            "status" to order.status.name,
            "previous_status" to previousStatus.name,
            "seller_id" to order.sellerId.toString(),
            "total_amount" to order.totalAmount,
            "\$insert_id" to "order_status_changed:${order.id}:${order.status.name}",
        )
        send(
            event = "order_status_changed",
            distinctId = order.buyerId.toString(),
            properties = properties,
        )
    }

    private fun send(event: String, distinctId: String, properties: Map<String, Any>) {
        val task = Runnable {
            try {
                val payload = linkedMapOf<String, Any>(
                    "api_key" to projectKey,
                    "event" to event,
                    "distinct_id" to distinctId,
                    "properties" to properties,
                )
                val body = objectMapper.writeValueAsString(payload)
                val request = HttpRequest.newBuilder(endpoint)
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build()
                val response = httpClient!!.send(request, HttpResponse.BodyHandlers.discarding())
                if (response.statusCode() !in 200..299) {
                    log.warn("PostHog event {} rejected with HTTP {}", event, response.statusCode())
                }
            } catch (ex: Exception) {
                log.warn("PostHog event {} failed: {}", event, ex.message)
            }
        }
        val exec = executor
        if (exec != null) {
            try {
                exec.execute(task)
            } catch (ex: Exception) {
                log.warn("PostHog event {} could not be scheduled: {}", event, ex.message)
            }
        } else {
            task.run()
        }
    }

    override fun destroy() {
        val exec = executor ?: return
        exec.shutdown()
        try {
            exec.awaitTermination(3, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            exec.shutdownNow()
        }
    }

    companion object {
        const val DEFAULT_HOST = "https://eu.i.posthog.com"
    }
}
