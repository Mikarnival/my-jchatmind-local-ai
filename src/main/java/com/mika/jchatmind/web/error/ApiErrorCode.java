package com.mika.jchatmind.web.error;

import org.springframework.http.HttpStatus;

/** Public messages are fixed. Upstream exception messages never become client-facing details. */
public enum ApiErrorCode {
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "One or more request fields are invalid."),
    MALFORMED_REQUEST(HttpStatus.BAD_REQUEST, "The request could not be read."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "The requested resource was not found."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "The HTTP method is not supported for this resource."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The request content type is not supported."),
    CAPABILITY_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "The requested capability is not enabled."),
    DEPENDENCY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "A required service is unavailable."),
    MODEL_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The configured model is unavailable."),
    UPSTREAM_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "A required service did not respond in time."),
    UPSTREAM_BAD_RESPONSE(HttpStatus.BAD_GATEWAY, "A required service returned an invalid response."),
    HTTP_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "The HTTP request could not be completed."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");

    private final HttpStatus status;
    private final String detail;
    ApiErrorCode(HttpStatus status, String detail) { this.status = status; this.detail = detail; }
    public HttpStatus status() { return status; }
    public String detail() { return detail; }
}
