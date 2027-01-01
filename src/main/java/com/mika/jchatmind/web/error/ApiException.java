package com.mika.jchatmind.web.error;

import java.util.Objects;

/** US-07.02 adapters will translate known upstream failures explicitly into this boundary exception. */
public final class ApiException extends RuntimeException {
    private final ApiErrorCode code;
    public ApiException(ApiErrorCode code) { this(code, null); }
    public ApiException(ApiErrorCode code, Throwable cause) {
        super(Objects.requireNonNull(code).detail(), cause);
        this.code = code;
    }
    public ApiErrorCode code() { return code; }
}
