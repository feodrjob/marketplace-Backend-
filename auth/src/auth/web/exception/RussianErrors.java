package auth.web.exception;

/** Русские сообщения HTTP API со стабильными типами ошибок и именами полей. */
public final class RussianErrors {
    private RussianErrors() {}

    public static String translate(String message) {
        if (message == null) return "Не удалось выполнить запрос";
        return switch (message) {
            case "Bad Request" -> "Некорректный запрос";
            case "Unauthorized" -> "Требуется авторизация";
            case "Forbidden" -> "Доступ запрещён";
            case "Conflict" -> "Конфликт данных";
            case "Not Found" -> "Не найдено";
            case "Service Unavailable" -> "Сервис временно недоступен";
            case "Unprocessable Entity" -> "Ошибка проверки данных";
            case "Failed to read request JSON" -> "Не удалось прочитать JSON запроса";
            case "Invalid email or password" -> "Неверный email или пароль";
            case "User with this email is already registered" -> "Пользователь с таким email уже зарегистрирован";
            case "Email is required" -> "Укажите email";
            case "Invalid email format" -> "Некорректный формат email";
            case "Password is required" -> "Укажите пароль";
            case "Password must be at least 8 characters" -> "Пароль должен содержать не менее 8 символов";
            case "Password must not contain whitespace" -> "Пароль не должен содержать пробелы";
            case "Company name is required" -> "Укажите название магазина";
            case "Company name cannot be empty" -> "Название магазина не может быть пустым";
            case "INN is required" -> "Укажите ИНН";
            case "INN must consist of 10 or 12 digits" -> "ИНН должен состоять из 10 или 12 цифр";
            case "Session is invalid or expired" -> "Сессия недействительна или истекла";
            case "Active access token required" -> "Требуется действующий токен доступа";
            case "Buyer can only change name and phone" -> "Покупатель может изменять только имя и телефон";
            case "Seller can only change company name and description" -> "Продавец может изменять только название и описание магазина";
            case "INN cannot be changed after registration" -> "ИНН нельзя изменить после регистрации";
            case "Admin profile cannot be changed through this scenario" -> "Редактирование профиля администратора недоступно";
            case "Invalid seller query" -> "Некорректные параметры поиска продавцов";
            case "Seller directory unavailable" -> "Справочник продавцов временно недоступен";
            default -> message;
        };
    }
}
