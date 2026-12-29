package com.djt.jukeanator_engine.domain.common.controller;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import com.djt.jukeanator_engine.domain.common.exception.EntityAlreadyExistsException;
import com.djt.jukeanator_engine.domain.common.exception.EntityDoesNotExistException;
import com.djt.jukeanator_engine.domain.common.exception.ResourceNotFoundException;
import com.djt.jukeanator_engine.domain.common.security.InvalidPrincipalException;
import com.djt.jukeanator_engine.domain.location.exception.GeoFenceViolationException;
import com.djt.jukeanator_engine.domain.location.exception.LocationOfflineException;
import com.djt.jukeanator_engine.domain.songqueue.exception.SongNotEligibleException;
import com.djt.jukeanator_engine.domain.user.exception.AccountNotVerifiedException;
import com.djt.jukeanator_engine.domain.user.exception.EmailAlreadyRegisteredException;
import com.djt.jukeanator_engine.domain.user.exception.IncorrectPasswordException;
import com.djt.jukeanator_engine.domain.user.exception.InvalidPasswordResetTokenException;
import com.djt.jukeanator_engine.domain.user.exception.InsufficientCreditsException;
import com.djt.jukeanator_engine.domain.user.exception.InvalidCredentialsException;
import com.djt.jukeanator_engine.domain.user.exception.PaymentException;
import com.djt.jukeanator_engine.domain.songplayer.exception.StreamToDeviceDeniedException;
import com.djt.jukeanator_engine.domain.user.exception.QueueAccessDeniedException;
import com.djt.jukeanator_engine.domain.user.exception.TooManyLoginAttemptsException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ObjectMapper objectMapper;

    public GlobalExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @ExceptionHandler(EntityDoesNotExistException.class)
    public void handleNotFound(EntityDoesNotExistException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.NOT_FOUND, ex, request);
        write(HttpStatus.NOT_FOUND, ex, response);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public void handleResourceNotFound(ResourceNotFoundException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.NOT_FOUND, ex, request);
        write(HttpStatus.NOT_FOUND, ex, response);
    }

    @ExceptionHandler(EntityAlreadyExistsException.class)
    public void handleAlreadyExists(EntityAlreadyExistsException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.CONFLICT, ex, request);
        write(HttpStatus.CONFLICT, ex, response);
    }

    @ExceptionHandler(InvalidPrincipalException.class)
    public void handleInvalidPrincipal(InvalidPrincipalException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.UNAUTHORIZED, ex, request);
        write(HttpStatus.UNAUTHORIZED, ex, response);
    }

    // Invalid login (unknown email or wrong password) is routine client behavior -- people
    // fat-finger their credentials constantly -- so it's logged at INFO, one level below the WARN
    // used for other expected 4xx outcomes, rather than treated as noteworthy.
    @ExceptionHandler(InvalidCredentialsException.class)
    public void handleInvalidCredentials(InvalidCredentialsException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("[{}] {} {} — {}: {}", HttpStatus.UNAUTHORIZED.value(), request.getMethod(),
                request.getRequestURI(), ex.getClass().getSimpleName(), ex.getMessage());
        write(HttpStatus.UNAUTHORIZED, ex, response);
    }

    // INFO, one line: LoginAttemptLimiter already logged a WARN when the block began, and an attack
    // can send any number of refused attempts.
    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public void handleTooManyLoginAttempts(TooManyLoginAttemptsException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        log.info("[{}] {} {} from {} — sign-in blocked for another {} s", HttpStatus.TOO_MANY_REQUESTS.value(),
                request.getMethod(), request.getRequestURI(), request.getRemoteAddr(), ex.getRetryAfterSeconds());
        ApiError error = new ApiError(ex.getMessage(), ex.getClass().getSimpleName(),
                HttpStatus.TOO_MANY_REQUESTS.value());
        writeBody(HttpStatus.TOO_MANY_REQUESTS, error, response,
                Map.of(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds())));
    }

    @ExceptionHandler(LocationOfflineException.class)
    public void handleLocationOffline(LocationOfflineException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.SERVICE_UNAVAILABLE, ex, request);
        write(HttpStatus.SERVICE_UNAVAILABLE, ex, response);
    }

    @ExceptionHandler(GeoFenceViolationException.class)
    public void handleGeoFenceViolation(GeoFenceViolationException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.FORBIDDEN, ex, request);
        write(HttpStatus.FORBIDDEN, ex, response);
    }

    @ExceptionHandler(PaymentException.class)
    public void handlePayment(PaymentException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.PAYMENT_REQUIRED, ex, request);
        write(HttpStatus.PAYMENT_REQUIRED, ex, response);
    }

    @ExceptionHandler(StreamToDeviceDeniedException.class)
    public void handleStreamToDeviceDenied(StreamToDeviceDeniedException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.FORBIDDEN, ex, request);
        writeBody(HttpStatus.FORBIDDEN, new StreamToDeviceDeniedError(ex.getMessage(),
                ex.getClass().getSimpleName(), HttpStatus.FORBIDDEN.value(), ex.getReason().name()),
                response);
    }

    @ExceptionHandler(QueueAccessDeniedException.class)
    public void handleQueueAccessDenied(QueueAccessDeniedException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.FORBIDDEN, ex, request);
        write(HttpStatus.FORBIDDEN, ex, response);
    }

    @ExceptionHandler(InsufficientCreditsException.class)
    public void handleInsufficientCredits(InsufficientCreditsException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.PAYMENT_REQUIRED, ex, request);
        write(HttpStatus.PAYMENT_REQUIRED, ex, response);
    }

    @ExceptionHandler(SongNotEligibleException.class)
    public void handleSongNotEligible(SongNotEligibleException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.CONFLICT, ex, request);
        write(HttpStatus.CONFLICT, ex, response);
    }

    // 403, never 401: the Web/Mobile UI treats a 401 as an expired session and signs out. More
    // specific than the InvalidCredentialsException handler, so Spring picks this one.
    @ExceptionHandler(AccountNotVerifiedException.class)
    public void handleAccountNotVerified(AccountNotVerifiedException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.FORBIDDEN, ex, request);
        write(HttpStatus.FORBIDDEN, ex, response);
    }

    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    public void handleEmailAlreadyRegistered(EmailAlreadyRegisteredException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.CONFLICT, ex, request);
        write(HttpStatus.CONFLICT, ex, response);
    }

    // 400, never 401: the Web/Mobile UI treats a 401 as an expired session and signs out.
    @ExceptionHandler(IncorrectPasswordException.class)
    public void handleIncorrectPassword(IncorrectPasswordException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.BAD_REQUEST, ex, request);
        write(HttpStatus.BAD_REQUEST, ex, response);
    }

    // 400, never 401, for the same reason as IncorrectPasswordException above.
    @ExceptionHandler(InvalidPasswordResetTokenException.class)
    public void handleInvalidPasswordResetToken(InvalidPasswordResetTokenException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.BAD_REQUEST, ex, request);
        write(HttpStatus.BAD_REQUEST, ex, response);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public void handleBadRequest(IllegalArgumentException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.BAD_REQUEST, ex, request);
        write(HttpStatus.BAD_REQUEST, ex, response);
    }

    // A request body that is missing, isn't valid JSON or doesn't fit the request type (e.g. a
    // required boolean left out) is the client's mistake, not a server bug: 400 with one log line,
    // not a 500 with a stack trace. The parser's own message (logged) names Jackson internals, so
    // the client gets a plain one.
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public void handleUnreadableBody(HttpMessageNotReadableException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.BAD_REQUEST, ex, request);
        write(HttpStatus.BAD_REQUEST, "The request body is missing or malformed.", ex, response);
    }

    // A path variable or request parameter of the wrong type, e.g. /api/locations/abc/... .
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public void handleArgumentTypeMismatch(MethodArgumentTypeMismatchException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        logExpected(HttpStatus.BAD_REQUEST, ex, request);
        write(HttpStatus.BAD_REQUEST, "Invalid value for '" + ex.getName() + "'.", ex, response);
    }

    // These three catch whatever wasn't anticipated by a specific handler above -- including
    // framework exceptions the Spring MVC layer itself raises and already knows the right status
    // for, e.g. NoResourceFoundException (404, hit whenever a request matches no controller and no
    // static resource, such as /api/locations on a standalone/slave instance where that endpoint is
    // intentionally absent). Note NoResourceFoundException is a *checked* ServletException, not a
    // RuntimeException, so it's handleGeneric() -- not handleRuntime() -- that actually receives it;
    // resolveAndHandle() below is shared by all three so the status/logging logic doesn't depend on
    // which one a given exception happens to land in.
    @ExceptionHandler(IOException.class)
    public void handleIO(IOException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        resolveAndHandle(ex, request, response);
    }

    @ExceptionHandler(RuntimeException.class)
    public void handleRuntime(RuntimeException ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        resolveAndHandle(ex, request, response);
    }

    @ExceptionHandler(Exception.class)
    public void handleGeneric(Exception ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        resolveAndHandle(ex, request, response);
    }

    // Spring's own framework exceptions (NoResourceFoundException, HttpRequestMethodNotSupportedException,
    // etc.) implement ErrorResponse and already know their correct HTTP status -- e.g. 404 for a
    // route/resource that was never expected to exist in this app.mode. Anything else (a genuine bug)
    // falls back to 500. Only the latter case is worth an ERROR-level stack trace in production.
    private void resolveAndHandle(Exception ex, HttpServletRequest request, HttpServletResponse response) throws IOException {
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        if (ex instanceof ErrorResponse errorResponse) {
            HttpStatus resolved = HttpStatus.resolve(errorResponse.getStatusCode().value());
            if (resolved != null) {
                status = resolved;
            }
        }
        if (response.isCommitted()) {
            // The response was already streaming (typically a SockJS xhr_streaming client that
            // disconnected, surfacing through Tomcat's async error dispatch). This is routine, and
            // no error body can be sent, so log one line rather than an ERROR stack trace.
            log.warn("[{}] {} {} — {} on already-committed response (client likely disconnected): {}",
                    status.value(), request.getMethod(), request.getRequestURI(),
                    ex.getClass().getSimpleName(), ex.getMessage());
        } else if (status.is5xxServerError()) {
            logUnexpected(ex, request);
        } else {
            logExpected(status, ex, request);
        }
        write(status, ex, response);
    }

    // Expected, business-level outcomes (404/409/401/503/400) — one line, no stack trace, so
    // routine client errors don't drown out real problems in production logs.
    private void logExpected(HttpStatus status, Exception ex, HttpServletRequest request) {
        log.warn("[{}] {} {} — {}: {}", status.value(), request.getMethod(),
                request.getRequestURI(), ex.getClass().getSimpleName(), ex.getMessage());
    }

    // Anything reaching here was not anticipated by a specific handler above — full stack trace
    // is what makes these debuggable once this is running unattended in production.
    private void logUnexpected(Exception ex, HttpServletRequest request) {
        log.error("[500] {} {} — unhandled {}", request.getMethod(), request.getRequestURI(),
                ex.getClass().getSimpleName(), ex);
    }

    // Write straight to the servlet response instead of returning a ResponseEntity. Some errors
    // (e.g. those surfacing through Tomcat's async error dispatch) reach us after the response
    // already has a Content-Type set from earlier processing - e.g. internet scanners hitting the
    // now-public-facing port with "Accept: application/javascript". Spring's message converters
    // treat that as a fixed "preset" type and refuse to write Jackson/ApiError into it even if the
    // ResponseEntity requests application/json, throwing HttpMessageNotWritableException and
    // masking the real error. Resetting the response before writing clears any such stale header.
    // A committed response (e.g. a SockJS xhr_streaming connection that dropped mid-stream) has
    // already sent its status and headers, and may already be using getOutputStream(), so
    // getWriter() would throw IllegalStateException. Nothing more can reach the client; skip the body.
    // The reset must not drop the CORS headers Spring Security's CorsFilter already added: without
    // them the native mobile app (a cross-origin caller) cannot read the error at all and only sees
    // "Failed to fetch" -- e.g. for a declined payment, a wrong password or too few credits.
    private void write(HttpStatus status, Exception ex, HttpServletResponse response) throws IOException {
        write(status, ex.getMessage(), ex, response);
    }

    private void write(HttpStatus status, String message, Exception ex, HttpServletResponse response) throws IOException {
        ApiError error = new ApiError(
                message,
                ex.getClass().getSimpleName(),
                status.value()
        );
        writeBody(status, error, response);
    }

    private void writeBody(HttpStatus status, Object body, HttpServletResponse response) throws IOException {
        writeBody(status, body, response, Map.of());
    }

    private void writeBody(HttpStatus status, Object body, HttpServletResponse response,
            Map<String, String> extraHeaders) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        Map<String, List<String>> corsHeaders = corsHeadersOf(response);
        response.reset();
        corsHeaders.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        extraHeaders.forEach(response::setHeader);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), body);
    }

    /** {@link ApiError}'s fields plus why Stream to Device was refused, for the Web UI. */
    private record StreamToDeviceDeniedError(String message, String error, int status, String reason) {
    }

    /** The response's CORS headers (Access-Control-* and Vary), in order, to restore after a reset. */
    private static Map<String, List<String>> corsHeadersOf(HttpServletResponse response) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (String name : response.getHeaderNames()) {
            String lower = name.toLowerCase(Locale.ROOT);
            if ((lower.startsWith("access-control-") || lower.equals("vary"))
                    && !headers.containsKey(name)) {
                headers.put(name, new ArrayList<>(response.getHeaders(name)));
            }
        }
        return headers;
    }
}
