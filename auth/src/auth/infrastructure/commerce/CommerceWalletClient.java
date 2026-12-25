package auth.infrastructure.commerce;

import auth.domain.repository.BonusWalletOpener;
import auth.exception.WalletOpenException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

// Вызывает Commerce, чтобы открыть кошелёк покупателя с нулевым балансом
public class CommerceWalletClient implements BonusWalletOpener {

    private final RestClient client;
    private final String token;

    public CommerceWalletClient(RestClient client, String token) {
        this.client = client;
        this.token = token;
    }

    @Override
    public void open(UUID buyerId) {
        if (token == null || token.isBlank()) {
            throw new WalletOpenException("Commerce wallet token is not configured");
        }
        try {
            client.put()
                    .uri("/internal/wallets/{buyerId}", buyerId)
                    .header("X-Internal-Token", token)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException exception) {
            throw new WalletOpenException("Commerce could not open the bonus wallet", exception);
        }
    }
}
