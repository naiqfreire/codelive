package com.codeliveapp.codelive_api.room;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.codeliveapp.codelive_api.room.RoomService.InvalidRoomRequestException;

@RestControllerAdvice(assignableTypes = RoomController.class)
public class RoomExceptionHandler {

    @ExceptionHandler(RoomNotFoundException.class)
    public ResponseEntity<Map<String, String>> notFound(RoomNotFoundException ex) {
        return error(HttpStatus.NOT_FOUND, "ROOM_NOT_FOUND");
    }

    @ExceptionHandler(RoomInactiveException.class)
    public ResponseEntity<Map<String, String>> inactive(RoomInactiveException ex) {
        return error(HttpStatus.GONE, "ROOM_INACTIVE");
    }

    @ExceptionHandler(RoomActiveException.class)
    public ResponseEntity<Map<String, String>> active(RoomActiveException ex) {
        return error(HttpStatus.CONFLICT, "ROOM_ACTIVE");
    }

    @ExceptionHandler(InvalidRoomRequestException.class)
    public ResponseEntity<Map<String, String>> invalid(InvalidRoomRequestException ex) {
        return error(HttpStatus.BAD_REQUEST, "Invalid request");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
