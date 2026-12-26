package auth.web.exception;

import auth.exception.AccountBannedException;
import auth.exception.EmailAlreadyUsedException;
import auth.exception.InnAlreadyUsedException;
import auth.exception.InvalidCredentialsException;
import auth.exception.InvalidTokenException;
import auth.exception.SellerShopNotFoundException;
import auth.exception.UserNotFoundException;
import auth.exception.ValidationException;
import auth.exception.WalletOpenException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.lang.reflect.Method;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");

    @Test
    @DisplayName("Обработчик Auth отдаёт problem+json для всех доменных ошибок")
    void mapsEveryAuthFailure() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "body");
        binding.addError(new FieldError("body", "email", "bad"));
        binding.addError(new FieldError("body", "email", "again"));
        Method method = GlobalExceptionHandlerTest.class.getDeclaredMethod("mapsEveryAuthFailure");
        MethodArgumentNotValidException validation = new MethodArgumentNotValidException(new MethodParameter(method, -1), binding);
        assertEquals(422, handler.handleValidation(validation, request).getStatusCode().value());
        assertEquals(422, handler.handleFieldValidation(new ValidationException("email", "bad"), request).getStatusCode().value());
        assertEquals(403, handler.handleAccountBanned(
                new AccountBannedException("spam", Instant.parse("2026-12-01T00:00:00Z"), null), request
        ).getStatusCode().value());
        assertEquals(400, handler.handleMalformedJson(
                new org.springframework.http.converter.HttpMessageNotReadableException("bad", new org.springframework.mock.http.MockHttpInputMessage(new byte[0])), request
        ).getStatusCode().value());
        assertEquals(HttpStatus.CONFLICT, handler.handleEmailAlreadyUsed(new EmailAlreadyUsedException("dup"), request).getStatusCode());
        assertEquals(401, handler.handleInvalidCredentials(new InvalidCredentialsException("bad"), request).getStatusCode().value());
        assertEquals(401, handler.handleInvalidToken(new InvalidTokenException("bad"), request).getStatusCode().value());
        assertEquals(401, handler.handleInvalidToken(new UserNotFoundException("missing"), request).getStatusCode().value());
        assertEquals(409, handler.handleInnAlreadyUsed(new InnAlreadyUsedException("inn"), request).getStatusCode().value());
        assertEquals(503, handler.handleWalletOpen(new WalletOpenException("down"), request).getStatusCode().value());
        assertEquals(404, handler.handleSellerShopNotFound(new SellerShopNotFoundException(), request).getStatusCode().value());
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "x", Integer.class, "page", new MethodParameter(method, -1), new IllegalArgumentException("bad")
        );
        assertEquals(400, handler.handleInvalidParameter(mismatch, request).getStatusCode().value());
    }
}
