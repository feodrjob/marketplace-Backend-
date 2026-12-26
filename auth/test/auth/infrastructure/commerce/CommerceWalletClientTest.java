package auth.infrastructure.commerce;

import auth.exception.WalletOpenException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommerceWalletClientTest {

    private static HttpServer server;
    private static String baseUrl;
    private static volatile int status = 204;
    private static volatile String lastToken = "";

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/wallets/", exchange -> {
            lastToken = exchange.getRequestHeaders().getFirst("X-Internal-Token");
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    @Test
    @DisplayName("Пустой токен и отказ Commerce дают WalletOpenException")
    void rejectsBlankTokenAndCommerceFailure() {
        CommerceWalletClient blank = new CommerceWalletClient(RestClient.builder().baseUrl(baseUrl).build(), " ");
        assertThrows(WalletOpenException.class, () -> blank.open(UUID.randomUUID()));
        CommerceWalletClient missing = new CommerceWalletClient(RestClient.builder().baseUrl(baseUrl).build(), null);
        assertThrows(WalletOpenException.class, () -> missing.open(UUID.randomUUID()));

        status = 204;
        CommerceWalletClient client = new CommerceWalletClient(RestClient.builder().baseUrl(baseUrl).build(), "secret");
        client.open(UUID.fromString("00000000-0000-0000-0000-000000000021"));
        assertEquals("secret", lastToken);

        status = 500;
        assertThrows(WalletOpenException.class, () -> client.open(UUID.randomUUID()));
    }
}
