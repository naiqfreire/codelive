package com.codeliveapp.codelive_api.auth;

import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class AuthExceptionHandler {

    static final String REGISTRATION_FAILED = "We couldn't create your account. Check your email and password and try again.";
    static final String INVALID_CREDENTIALS = "Invalid email or password. Check your details and try again.";

    @ExceptionHandler(AuthService.DuplicateEmailException.class)
    public ResponseEntity<Map<String, String>> duplicateEmail(AuthService.DuplicateEmailException ex) {
        return error(HttpStatus.CONFLICT, REGISTRATION_FAILED);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, String>> dataIntegrity(DataIntegrityViolationException ex) {
        return error(HttpStatus.CONFLICT, REGISTRATION_FAILED);
    }

    @ExceptionHandler(AuthService.InvalidCredentialsException.class)
    public ResponseEntity<Map<String, String>> invalidCredentials(AuthService.InvalidCredentialsException ex) {
        return error(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS);
    }

    @ExceptionHandler({InvalidRefreshTokenException.class, AuthService.UnauthorizedException.class})
    public ResponseEntity<Map<String, String>> unauthorized(RuntimeException ex) {
        return error(HttpStatus.UNAUTHORIZED, "Unauthorized");
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, String>> invalidRequest(Exception ex) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
