package media.exception

enum class MediaError { INVALID_REQUEST, FORBIDDEN, NOT_FOUND, IN_USE, TOO_LARGE, UNSUPPORTED_TYPE, UNAVAILABLE }

/** Ошибки сценариев Media, не зависящие от HTTP. */
class MediaException(val error: MediaError, message: String) : RuntimeException(message)
