package net.rafaelinfante.payments.api;

import java.util.LinkedHashMap;
import java.util.Map;
import net.rafaelinfante.payments.domain.IdempotencyConflictException;
import net.rafaelinfante.payments.domain.InvalidStateTransitionException;
import net.rafaelinfante.payments.domain.PaymentNotFoundException;
import net.rafaelinfante.payments.gateway.GatewayException;
import net.rafaelinfante.payments.gateway.UnknownGatewayException;
import net.rafaelinfante.payments.webhook.WebhookVerificationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Translates domain and gateway failures into RFC 9457 problem responses. Each carries a
 * stable machine-readable {@code code} alongside the human-readable detail.
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(PaymentNotFoundException.class)
    ProblemDetail handleNotFound(PaymentNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "payment_not_found", e.getMessage());
    }

    @ExceptionHandler(InvalidStateTransitionException.class)
    ProblemDetail handleInvalidTransition(InvalidStateTransitionException e) {
        return problem(HttpStatus.CONFLICT, "invalid_state_transition", e.getMessage());
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ProblemDetail handleIdempotencyConflict(IdempotencyConflictException e) {
        return problem(HttpStatus.CONFLICT, "idempotency_conflict", e.getMessage());
    }

    @ExceptionHandler(UnknownGatewayException.class)
    ProblemDetail handleUnknownGateway(UnknownGatewayException e) {
        return problem(HttpStatus.BAD_REQUEST, "unknown_gateway", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail handleIllegalArgument(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "invalid_request", e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail handleValidation(MethodArgumentNotValidException e) {
        Map<String, String> errors = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(fe -> errors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "validation_failed", "request validation failed");
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(WebhookVerificationException.class)
    ProblemDetail handleWebhookVerification(WebhookVerificationException e) {
        return problem(HttpStatus.BAD_REQUEST, "webhook_verification_failed", e.getMessage());
    }

    @ExceptionHandler(GatewayException.class)
    ProblemDetail handleGateway(GatewayException e) {
        log.warn("gateway {} failed: {}", e.gatewayId(), e.getMessage());
        return problem(HttpStatus.BAD_GATEWAY, "gateway_error",
                "the payment gateway could not be reached or returned an error");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail handleNoResource(NoResourceFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "not_found", "no resource found at " + e.getResourcePath());
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception e) {
        log.error("unhandled error", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal_error", "an unexpected error occurred");
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(status.getReasonPhrase());
        problem.setProperty("code", code);
        return problem;
    }
}
