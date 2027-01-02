package com.codeliveapp.codelive_api.spectator;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.codeliveapp.codelive_api.room.Room;
import com.codeliveapp.codelive_api.room.RoomHeartbeatService;
import com.codeliveapp.codelive_api.room.RoomInactiveException;
import com.codeliveapp.codelive_api.room.RoomNotFoundException;
import com.codeliveapp.codelive_api.room.RoomRepository;
import com.codeliveapp.codelive_api.room.RoomStatus;
import com.codeliveapp.codelive_api.workspace.WorkspaceItem;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemNotFoundException;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemRepository;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemRepository.WorkspaceItemSummary;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemType;
import com.codeliveapp.codelive_api.workspace.WorkspaceNotAFileException;
import com.codeliveapp.codelive_api.workspace.dto.ContentResponse;
import com.codeliveapp.codelive_api.workspace.dto.WorkspaceItemResponse;
import com.codeliveapp.codelive_api.workspace.dto.WorkspaceTreeResponse;

@RestController
@RequestMapping("/rooms/{code}/watch")
public class SpectatorWorkspaceController {

    private final RoomRepository roomRepository;
    private final RoomHeartbeatService heartbeatService;
    private final WorkspaceItemRepository workspaceItemRepository;

    public SpectatorWorkspaceController(
            RoomRepository roomRepository,
            RoomHeartbeatService heartbeatService,
            WorkspaceItemRepository workspaceItemRepository) {
        this.roomRepository = roomRepository;
        this.heartbeatService = heartbeatService;
        this.workspaceItemRepository = workspaceItemRepository;
    }

    @GetMapping("/items")
    public ResponseEntity<WorkspaceTreeResponse> tree(@PathVariable String code, Authentication authentication) {
        Room room = requireRoomForSpectator(code, authentication);
        Comparator<WorkspaceItemSummary> order = Comparator
                .comparing((WorkspaceItemSummary item) -> item.getType() != WorkspaceItemType.FOLDER)
                .thenComparing(item -> item.getName().toLowerCase(Locale.ROOT));
        List<WorkspaceItemResponse> items = workspaceItemRepository.findSummariesByRoomId(room.getId()).stream()
                .sorted(order)
                .map(summary -> new WorkspaceItemResponse(
                        summary.getId(),
                        summary.getParentId(),
                        summary.getName(),
                        summary.getType(),
                        summary.getExtension(),
                        summary.getCreatedAt(),
                        summary.getUpdatedAt()))
                .toList();
        return ResponseEntity.ok(new WorkspaceTreeResponse(items));
    }

    @GetMapping("/items/{id}/content")
    public ResponseEntity<ContentResponse> content(
            @PathVariable String code,
            @PathVariable UUID id,
            Authentication authentication) {
        Room room = requireRoomForSpectator(code, authentication);
        WorkspaceItem item = workspaceItemRepository.findByIdAndRoomId(id, room.getId())
                .orElseThrow(WorkspaceItemNotFoundException::new);
        if (item.getType() != WorkspaceItemType.FILE) {
            throw new WorkspaceNotAFileException();
        }
        String content = item.getContent() == null ? "" : item.getContent();
        return ResponseEntity.ok(new ContentResponse(content));
    }

    private Room requireRoomForSpectator(String rawCode, Authentication authentication) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof SpectatorPrincipal principal)) {
            throw new SpectatorAuthException();
        }
        String code = rawCode == null ? null : rawCode.trim().toUpperCase(Locale.ROOT);
        if (!principal.roomCode().equals(code)) {
            throw new SpectatorAuthException();
        }
        Room room = roomRepository.findByCode(code).orElseThrow(RoomNotFoundException::new);
        heartbeatService.syncStatusFromHeartbeat(room);
        if (room.getStatus() != RoomStatus.ACTIVE) {
            throw new RoomInactiveException();
        }
        return room;
    }
}
