package com.codeliveapp.codelive_api.workspace;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.codeliveapp.codelive_api.workspace.WorkspaceService.InvalidWorkspaceRequestException;

@RestControllerAdvice(assignableTypes = WorkspaceController.class)
public class WorkspaceExceptionHandler {

    @ExceptionHandler(WorkspaceLimitExceededException.class)
    public ResponseEntity<Map<String, String>> limitExceeded(WorkspaceLimitExceededException ex) {
        return error(HttpStatus.BAD_REQUEST, "LIMIT_EXCEEDED");
    }

    @ExceptionHandler(WorkspaceItemNotFoundException.class)
    public ResponseEntity<Map<String, String>> notFound(WorkspaceItemNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, "WORKSPACE_ITEM_NOT_FOUND");
    }

    @ExceptionHandler(WorkspaceConflictException.class)
    public ResponseEntity<Map<String, String>> conflict(WorkspaceConflictException ex) {
        return error(HttpStatus.CONFLICT, "NAME_CONFLICT");
    }

    @ExceptionHandler(WorkspaceInvalidMoveException.class)
    public ResponseEntity<Map<String, String>> invalidMove(WorkspaceInvalidMoveException ex) {
        return error(HttpStatus.CONFLICT, "INVALID_MOVE");
    }

    @ExceptionHandler(WorkspaceNotAFileException.class)
    public ResponseEntity<Map<String, String>> notAFile(WorkspaceNotAFileException ex) {
        return error(HttpStatus.BAD_REQUEST, "NOT_A_FILE");
    }

    @ExceptionHandler(InvalidWorkspaceRequestException.class)
    public ResponseEntity<Map<String, String>> invalidRequest(InvalidWorkspaceRequestException ex) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
