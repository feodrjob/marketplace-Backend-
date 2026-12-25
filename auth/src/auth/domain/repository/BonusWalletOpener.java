package auth.domain.repository;

import java.util.UUID;

// Порт открытия бонусного счёта покупателя в Commerce
public interface BonusWalletOpener {

    void open(UUID buyerId);
}
