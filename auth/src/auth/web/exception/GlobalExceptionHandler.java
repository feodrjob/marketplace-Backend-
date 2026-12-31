package auth.web.exception;

import auth.exception.AccountBannedException;
import auth.exception.EmailAlreadyUsedException;
import auth.exception.FieldValidationException;
import auth.exception.InvalidCredentialsException;
import auth.exception.InvalidTokenException;
import auth.exception.UserNotFoundException;
import auth.exception.SellerShopNotFoundException;
import auth.web.dto.error.AccountBannedProblemResponse;
import auth.web.dto.error.ProblemResponse;
import auth.web.dto.error.ValidationProblemResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import auth.exception.InnAlreadyUsedException;
import auth.exception.WalletOpenException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final MediaType PROBLEM_JSON = MediaType.parseMediaType("application/problem+json");
    private static final String MALFORMED_JSON = "Failed to read request JSON";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ValidationProblemResponse> handleValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        Map<String, String> details = new LinkedHashMap<>();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            details.putIfAbsent(error.getField(), RussianErrors.translate(error.getDefaultMessage()));
        }
        return unprocessable(details, request);
    }

    @ExceptionHandler(FieldValidationException.class)
    public ResponseEntity<ValidationProblemResponse> handleFieldValidation(
            FieldValidationException exception,
            HttpServletRequest request
    ) {
        Map<String, String> details = new LinkedHashMap<>();
        exception.getDetails().forEach((field, message) -> details.put(field, RussianErrors.translate(message)));
        return unprocessable(details, request);
    }

    @ExceptionHandler(AccountBannedException.class)
    public ResponseEntity<AccountBannedProblemResponse> handleAccountBanned(
            AccountBannedException exception,
            HttpServletRequest request
    ) {
        AccountBannedProblemResponse body = new AccountBannedProblemResponse(
                "AccountBanned",
                "Forbidden",
                HttpStatus.FORBIDDEN.value(),
                exception.getMessage(),
                exception.getReason(),
                exception.getBannedAt(),
                exception.getExpiresAt(),
                request.getRequestURI(),
                Instant.now()
        );
        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .contentType(PROBLEM_JSON)
                .body(body);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemResponse> handleMalformedJson(
            HttpMessageNotReadableException exception,
            HttpServletRequest request
    ) {
        return problem(HttpStatus.BAD_REQUEST, "Bad Request", MALFORMED_JSON, request);
    }

    @ExceptionHandler(EmailAlreadyUsedException.class)
    public ResponseEntity<ProblemResponse> handleEmailAlreadyUsed(
            EmailAlreadyUsedException exception,
            HttpServletRequest request
    ) {
        return problem(HttpStatus.CONFLICT, "Conflict", exception.getMessage(), request);
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ProblemResponse> handleInvalidCredentials(
            InvalidCredentialsException exception,
            HttpServletRequest request
    ) {
        return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", exception.getMessage(), request);
    }

    @ExceptionHandler({InvalidTokenException.class, UserNotFoundException.class})
    public ResponseEntity<ProblemResponse> handleInvalidToken(
            RuntimeException exception,
            HttpServletRequest request
    ) {
        return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", exception.getMessage(), request);
    }

    @ExceptionHandler(InnAlreadyUsedException.class)
    public ResponseEntity <ProblemResponse> handleInnAlreadyUsed(
            InnAlreadyUsedException exception,
            HttpServletRequest request
    ) {
        return problem (
                HttpStatus.CONFLICT,
                "Conflict",
                exception.getMessage(),
                request
        );
    }

    // Возвращаем 503, если Commerce не открыл бонусный счёт.
    @ExceptionHandler(WalletOpenException.class)
    public ResponseEntity<ProblemResponse> handleWalletOpen(
            WalletOpenException exception,
            HttpServletRequest request
    ) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", exception.getMessage(), request);
    }

    // Возвращаем 404 для отсутствующего магазина.
    @ExceptionHandler(SellerShopNotFoundException.class)
    public ResponseEntity<ProblemResponse> handleSellerShopNotFound(
            SellerShopNotFoundException exception,
            HttpServletRequest request
    ) {
        return problem(HttpStatus.NOT_FOUND, "Not Found", exception.getMessage(), request);
    }

    // Возвращаем 400 для неверных параметров.
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemResponse> handleInvalidParameter(
            MethodArgumentTypeMismatchException exception,
            HttpServletRequest request
    ) {
        return problem(HttpStatus.BAD_REQUEST, "Bad Request",
                "Некорректное значение параметра '" + exception.getName() + "'", request);
    }

    private ResponseEntity<ValidationProblemResponse> unprocessable(
            Map<String, String> details,
            HttpServletRequest request
    ) {
        ValidationProblemResponse body = ValidationProblemResponse.builder()
                .type("ValidationError")
                .title("Ошибка проверки данных")
                .status(HttpStatus.UNPROCESSABLE_CONTENT.value())
                .details(details)
                .instance(request.getRequestURI())
                .timestamp(Instant.now())
                .build();
        return ResponseEntity
                .status(HttpStatus.UNPROCESSABLE_CONTENT)
                .contentType(PROBLEM_JSON)
                .body(body);
    }

    private ResponseEntity<ProblemResponse> problem(
            HttpStatus status,
            String title,
            String detail,
            HttpServletRequest request
    ) {
        ProblemResponse body = ProblemResponse.builder()
                .type("about:blank")
                .title(RussianErrors.translate(title))
                .status(status.value())
                .detail(RussianErrors.translate(detail))
                .instance(request.getRequestURI())
                .timestamp(Instant.now())
                .build();
        return ResponseEntity
                .status(status)
                .contentType(PROBLEM_JSON)
                .body(body);
    }
}
