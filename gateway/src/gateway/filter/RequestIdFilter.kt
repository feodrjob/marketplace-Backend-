package gateway.filter

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.Collections
import java.util.Enumeration
import java.util.UUID

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestIdFilter : OncePerRequestFilter() {

    private val log = LoggerFactory.getLogger(RequestIdFilter::class.java)

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val incoming = request.getHeader(REQUEST_ID_HEADER)?.trim()
        val requestId = if (!incoming.isNullOrEmpty() && incoming.length <= 128) {
            incoming
        } else {
            UUID.randomUUID().toString()
        }

        val wrappedRequest = RequestIdHeaderWrapper(request, requestId)
        response.setHeader(REQUEST_ID_HEADER, requestId)

        val startNanos = System.nanoTime()
        try {
            filterChain.doFilter(wrappedRequest, response)
        } finally {
            val durationMs = (System.nanoTime() - startNanos) / 1_000_000
            log.info(
                "gateway request method={} path={} status={} durationMs={} requestId={}",
                request.method,
                request.requestURI,
                response.status,
                durationMs,
                requestId,
            )
        }
    }

    private class RequestIdHeaderWrapper(
        request: HttpServletRequest,
        private val requestId: String,
    ) : HttpServletRequestWrapper(request) {
        override fun getHeader(name: String): String? =
            if (name.equals(REQUEST_ID_HEADER, ignoreCase = true)) requestId else super.getHeader(name)

        override fun getHeaders(name: String): Enumeration<String> =
            if (name.equals(REQUEST_ID_HEADER, ignoreCase = true)) {
                Collections.enumeration(listOf(requestId))
            } else {
                super.getHeaders(name)
            }

        override fun getHeaderNames(): Enumeration<String> {
            val names = LinkedHashSet<String>()
            val original = super.getHeaderNames()
            while (original.hasMoreElements()) {
                names.add(original.nextElement())
            }
            names.add(REQUEST_ID_HEADER)
            return Collections.enumeration(names)
        }
    }

    companion object {
        const val REQUEST_ID_HEADER = "X-Request-Id"
    }
}
