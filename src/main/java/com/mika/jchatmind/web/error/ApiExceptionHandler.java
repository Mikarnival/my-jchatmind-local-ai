package com.mika.jchatmind.web.error;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@RestControllerAdvice
public final class ApiExceptionHandler extends ResponseEntityExceptionHandler {
    public record FieldViolation(String field, String message) {}

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<Object> handleApiException(ApiException failure, HttpServletRequest request) {
        if (!ApiRequestIdFilter.isApiRequest(request)) throw failure;
        return response(failure.code(), failure.code().status(), List.of(), new HttpHeaders(), request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception failure, HttpServletRequest request) throws Exception {
        if (!ApiRequestIdFilter.isApiRequest(request)) throw failure;
        return response(ApiErrorCode.INTERNAL_ERROR, ApiErrorCode.INTERNAL_ERROR.status(), List.of(), new HttpHeaders(), request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception failure, Object ignoredBody, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest webRequest) {
        var request = ((ServletWebRequest) webRequest).getRequest();
        if (!ApiRequestIdFilter.isApiRequest(request)) {
            return super.handleExceptionInternal(failure, ignoredBody, headers, status, webRequest);
        }
        List<FieldViolation> errors = new ArrayList<>();
        boolean validation = failure instanceof MethodArgumentNotValidException || failure instanceof HandlerMethodValidationException;
        if (failure instanceof MethodArgumentNotValidException invalid) {
            invalid.getBindingResult().getFieldErrors().forEach(error -> errors.add(new FieldViolation(error.getField(), error.getDefaultMessage())));
        } else if (failure instanceof HandlerMethodValidationException invalid) {
            invalid.getParameterValidationResults().forEach(result -> {
                String name = result.getMethodParameter().getParameterName();
                String field = name == null ? "arg" + result.getMethodParameter().getParameterIndex() : name;
                result.getResolvableErrors().forEach(error -> errors.add(new FieldViolation(field, error.getDefaultMessage())));
            });
        }
        errors.sort(Comparator.comparing(FieldViolation::field).thenComparing(FieldViolation::message));
        ApiErrorCode code = switch (status.value()) {
            case 400 -> validation ? ApiErrorCode.VALIDATION_ERROR : ApiErrorCode.MALFORMED_REQUEST;
            case 404 -> ApiErrorCode.RESOURCE_NOT_FOUND;
            case 405 -> ApiErrorCode.METHOD_NOT_ALLOWED;
            case 415 -> ApiErrorCode.UNSUPPORTED_MEDIA_TYPE;
            case 503 -> ApiErrorCode.DEPENDENCY_UNAVAILABLE;
            case 500 -> ApiErrorCode.INTERNAL_ERROR;
            default -> ApiErrorCode.HTTP_ERROR;
        };
        var response = response(code, status, errors, headers, request);
        return super.handleExceptionInternal(failure, response.getBody(), response.getHeaders(), status, webRequest);
    }

    private ResponseEntity<Object> response(ApiErrorCode code, HttpStatusCode status, List<FieldViolation> errors,
                                             HttpHeaders originalHeaders, HttpServletRequest request) {
        String id = ApiRequestIdFilter.getOrCreate(request);
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, code.detail());
        problem.setType(URI.create("urn:jchatmind:problem:" + code.name().toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setInstance(URI.create("urn:uuid:" + id));
        problem.setProperty("code", code.name());
        problem.setProperty("requestId", id);
        problem.setProperty("errors", List.copyOf(errors));
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(originalHeaders);
        headers.set(ApiRequestIdFilter.HEADER, id);
        return new ResponseEntity<>(problem, headers, status);
    }
}
