package com.artivisi.accountingfinance.controller;

import jakarta.persistence.EntityNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.ZoneId;
import java.time.LocalDateTime;

/**
 * Exception handler for web (HTML) controllers.
 * Renders error pages for browser requests (Accept: text/html).
 * Has higher priority than RestExceptionHandler.
 */
@ControllerAdvice
@Order(1)
@Slf4j
@RequiredArgsConstructor
public class WebExceptionHandler {

    private static final String HX_REQUEST_HEADER = "HX-Request";

    private final RestExceptionHandler restExceptionHandler;

    private static final String ATTR_TIMESTAMP = "timestamp";

    /** An htmx request from a page; the page shows the response's message (static/js/htmx-errors.js). */
    private boolean isHtmxPageRequest(HttpServletRequest request) {
        return request.getHeader(HX_REQUEST_HEADER) != null && !request.getRequestURI().startsWith("/api/");
    }

    /**
     * A refused business rule on an htmx action ("only drafts can be posted", a missing fiscal
     * period). The operator pressed a button on a page and needs the reason, so the message is
     * returned as is. Other callers get the masked response of {@link RestExceptionHandler}.
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<RestExceptionHandler.ErrorResponse> handleIllegalState(IllegalStateException ex,
                                                                                HttpServletRequest request) {
        if (!isHtmxPageRequest(request)) {
            return restExceptionHandler.handleIllegalState(ex);
        }
        log.warn("htmx action refused: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new RestExceptionHandler.ErrorResponse(HttpStatus.CONFLICT.value(), "Conflict",
                        ex.getMessage(), LocalDateTime.now(ZoneId.systemDefault())));
    }

    /** Invalid input on an htmx action; see {@link #handleIllegalState}. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<RestExceptionHandler.ErrorResponse> handleIllegalArgument(IllegalArgumentException ex,
                                                                                   HttpServletRequest request) {
        if (!isHtmxPageRequest(request)) {
            return restExceptionHandler.handleIllegalArgument(ex);
        }
        log.warn("htmx action invalid: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new RestExceptionHandler.ErrorResponse(HttpStatus.BAD_REQUEST.value(), "Bad Request",
                        ex.getMessage(), LocalDateTime.now(ZoneId.systemDefault())));
    }

    private boolean isHtmlRequest(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        return accept != null && accept.contains("text/html");
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public Object handleAccessDenied(RuntimeException ex, HttpServletRequest request,
                                     HttpServletResponse response, Model model) {
        log.warn("Access denied: {}", ex.getMessage());
        if (!isHtmlRequest(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new RestExceptionHandler.ErrorResponse(
                            HttpStatus.FORBIDDEN.value(), "Forbidden",
                            "Akses ditolak.", LocalDateTime.now(ZoneId.systemDefault())));
        }
        response.setStatus(HttpStatus.FORBIDDEN.value());
        model.addAttribute(ATTR_TIMESTAMP, LocalDateTime.now(ZoneId.systemDefault()));
        return "error/403";
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public Object handleEntityNotFound(EntityNotFoundException ex, HttpServletRequest request,
                                       HttpServletResponse response, Model model) {
        log.warn("Entity not found: {}", ex.getMessage());
        if (!isHtmlRequest(request)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new RestExceptionHandler.ErrorResponse(
                            HttpStatus.NOT_FOUND.value(), "Not Found",
                            "Resource tidak ditemukan.", LocalDateTime.now(ZoneId.systemDefault())));
        }
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute(ATTR_TIMESTAMP, LocalDateTime.now(ZoneId.systemDefault()));
        return "error/404";
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public Object handleNoResourceFound(NoResourceFoundException ex, HttpServletRequest request,
                                        HttpServletResponse response, Model model) {
        log.debug("Resource not found: {}", ex.getResourcePath());
        if (!isHtmlRequest(request)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new RestExceptionHandler.ErrorResponse(
                            HttpStatus.NOT_FOUND.value(), "Not Found",
                            "Resource tidak ditemukan.", LocalDateTime.now(ZoneId.systemDefault())));
        }
        response.setStatus(HttpStatus.NOT_FOUND.value());
        model.addAttribute(ATTR_TIMESTAMP, LocalDateTime.now(ZoneId.systemDefault()));
        return "error/404";
    }
}
