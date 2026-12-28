package com.codeliveapp.codelive_api.room;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.codeliveapp.codelive_api.auth.AuthService;
import com.codeliveapp.codelive_api.room.dto.CreateRoomRequest;
import com.codeliveapp.codelive_api.room.dto.RoomLookupResponse;
import com.codeliveapp.codelive_api.room.dto.RoomResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/rooms")
public class RoomController {

    private final RoomService roomService;

    public RoomController(RoomService roomService) {
        this.roomService = roomService;
    }

    @PostMapping
    public ResponseEntity<RoomResponse> create(
            @Valid @RequestBody CreateRoomRequest request,
            Authentication authentication) {
        Room room = roomService.createRoom(requireUserId(authentication), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(RoomResponse.from(room));
    }

    @GetMapping
    public ResponseEntity<List<RoomResponse>> list(Authentication authentication) {
        UUID hostId = requireUserId(authentication);
        List<RoomResponse> rooms = roomService.listOwnRooms(hostId).stream()
                .map(RoomResponse::from)
                .toList();
        return ResponseEntity.ok(rooms);
    }

    @GetMapping("/{code}/lookup")
    public ResponseEntity<RoomLookupResponse> lookup(@PathVariable String code) {
        return ResponseEntity.ok(roomService.lookupRoom(code));
    }

    @DeleteMapping("/{code}")
    public ResponseEntity<Void> delete(@PathVariable String code, Authentication authentication) {
        roomService.deleteRoom(requireUserId(authentication), code);
        return ResponseEntity.noContent().build();
    }

    private static UUID requireUserId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UUID userId)) {
            throw new AuthService.UnauthorizedException();
        }
        return userId;
    }
}
