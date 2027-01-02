package com.codeliveapp.codelive_api.spectator;

import java.util.Map;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.codeliveapp.codelive_api.room.RoomInactiveException;
import com.codeliveapp.codelive_api.room.RoomNotFoundException;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemNotFoundException;
import com.codeliveapp.codelive_api.workspace.WorkspaceNotAFileException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = { RoomJoinController.class, SpectatorWorkspaceController.class })
public class SpectatorExceptionHandler {

    @ExceptionHandler(RoomNotFoundException.class)
    public ResponseEntity<Map<String, String>> roomNotFound(RoomNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND");
    }

    @ExceptionHandler(RoomInactiveException.class)
    public ResponseEntity<Map<String, String>> roomInactive(RoomInactiveException ex) {
        return error(HttpStatus.GONE, "ROOM_INACTIVE");
    }

    @ExceptionHandler(InvalidNicknameException.class)
    public ResponseEntity<Map<String, String>> invalidNickname(InvalidNicknameException ex) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_NICKNAME");
    }

    @ExceptionHandler(NicknameTakenException.class)
    public ResponseEntity<Map<String, String>> nicknameTaken(NicknameTakenException ex) {
        return error(HttpStatus.CONFLICT, "NICKNAME_TAKEN");
    }

    @ExceptionHandler(RoomFullException.class)
    public ResponseEntity<Map<String, String>> roomFull(RoomFullException ex) {
        return error(HttpStatus.CONFLICT, "ROOM_FULL");
    }

    @ExceptionHandler(WrongRoomPasswordException.class)
    public ResponseEntity<Map<String, String>> wrongPassword(WrongRoomPasswordException ex) {
        return error(HttpStatus.UNAUTHORIZED, "WRONG_PASSWORD");
    }

    @ExceptionHandler(SpectatorAuthException.class)
    public ResponseEntity<Map<String, String>> forbidden(SpectatorAuthException ex) {
        return error(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }

    @ExceptionHandler(WorkspaceItemNotFoundException.class)
    public ResponseEntity<Map<String, String>> itemNotFound(WorkspaceItemNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, "WORKSPACE_ITEM_NOT_FOUND");
    }

    @ExceptionHandler(WorkspaceNotAFileException.class)
    public ResponseEntity<Map<String, String>> notAFile(WorkspaceNotAFileException ex) {
        return error(HttpStatus.BAD_REQUEST, "NOT_A_FILE");
    }

    @ExceptionHandler({ MethodArgumentNotValidException.class, HttpMessageNotReadableException.class })
    public ResponseEntity<Map<String, String>> invalidRequest(Exception ex) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String code) {
        return ResponseEntity.status(status).body(Map.of("error", code));
    }
}
