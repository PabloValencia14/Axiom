package org.readera.openreadera.data.ai

import java.io.IOException

enum class AiErrorKind {
    NOT_CONFIGURED,
    SESSION_EXPIRED,
    PLAN_NOT_ENABLED,
    NOT_ELIGIBLE,
    USAGE_LIMIT,
    OFFLINE,
    UNAVAILABLE,
    UNSUPPORTED,
    GENERAL
}

class AiException(val kind: AiErrorKind, message: String, cause: Throwable? = null) : IOException(message, cause)
