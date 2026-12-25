package auth.domain.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class BonusWalletTestConfiguration {

    @Bean
    @Primary
    public RecordingBonusWalletOpener bonusWalletOpener() {
        return new RecordingBonusWalletOpener();
    }
}
