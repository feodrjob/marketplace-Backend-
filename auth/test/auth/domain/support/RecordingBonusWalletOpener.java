package auth.domain.support;

import auth.domain.repository.BonusWalletOpener;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Запоминает покупателей, для которых регистрация открыла бонусный счёт
public class RecordingBonusWalletOpener implements BonusWalletOpener {

    public final List<UUID> opened = new ArrayList<>();

    @Override
    public void open(UUID buyerId) {
        opened.add(buyerId);
    }
}
