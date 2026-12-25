package auth.exception;

// 503 — Commerce не открыл бонусный счёт при регистрации покупателя
public class WalletOpenException extends AuthException {

    public WalletOpenException(String message) {
        super(message);
    }

    public WalletOpenException(String message, Throwable cause) {
        super(message);
        initCause(cause);
    }
}
