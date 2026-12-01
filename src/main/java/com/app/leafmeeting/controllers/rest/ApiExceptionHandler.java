package com.app.leafmeeting.controllers.rest;

import com.app.leafmeeting.dtos.ApiErrorResponse;
import com.app.leafmeeting.services.AuthException;
import com.app.leafmeeting.services.ApiNotImplementedException;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(AuthException.class)
    public ResponseEntity<ApiErrorResponse> handleAuthentication(AuthException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(new ApiErrorResponse(exception.getCode(), exception.getMessage(), Instant.now()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleDataConflict(DataIntegrityViolationException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiErrorResponse(
                        "DATA_CONFLICT", "The request conflicts with existing data", Instant.now()));
    }

    @ExceptionHandler(ApiNotImplementedException.class)
    public ResponseEntity<ApiErrorResponse> handleNotImplemented(ApiNotImplementedException exception) {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                .body(new ApiErrorResponse("NOT_IMPLEMENTED", exception.getMessage(), Instant.now()));
    }
}
