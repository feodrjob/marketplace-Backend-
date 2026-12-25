package auth.config;

import auth.domain.repository.BonusWalletOpener;
import auth.infrastructure.commerce.CommerceWalletClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class CommerceClientConfig {

    @Bean
    @ConditionalOnMissingBean(BonusWalletOpener.class)
    public BonusWalletOpener bonusWalletOpener(
            @Value("${auth.commerce.base-url:http://localhost:8084}") String baseUrl,
            @Value("${auth.commerce.internal-token:}") String token
    ) {
        return new CommerceWalletClient(RestClient.builder().baseUrl(baseUrl).build(), token);
    }
}
