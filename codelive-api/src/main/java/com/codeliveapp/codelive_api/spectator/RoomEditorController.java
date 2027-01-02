package com.codeliveapp.codelive_api.spectator;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import com.codeliveapp.codelive_api.room.Room;
import com.codeliveapp.codelive_api.room.RoomRepository;
import com.codeliveapp.codelive_api.spectator.dto.EditorUpdate;
import com.codeliveapp.codelive_api.spectator.dto.EditorUpdateRequest;
import com.codeliveapp.codelive_api.workspace.WorkspaceItem;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemRepository;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemType;

import java.security.Principal;

@Controller
public class RoomEditorController {

    private final RoomRepository roomRepository;
    private final WorkspaceItemRepository workspaceItemRepository;
    private final SimpMessagingTemplate messagingTemplate;

    public RoomEditorController(
            RoomRepository roomRepository,
            WorkspaceItemRepository workspaceItemRepository,
            SimpMessagingTemplate messagingTemplate) {
        this.roomRepository = roomRepository;
        this.workspaceItemRepository = workspaceItemRepository;
        this.messagingTemplate = messagingTemplate;
    }

    @MessageMapping("/room/{code}/editor")
    public void editorUpdate(
            @DestinationVariable String code,
            @Payload EditorUpdateRequest request,
            Principal principal) {
        if (principal == null) {
            return;
        }
        UUID hostId;
        try {
            hostId = UUID.fromString(principal.getName());
        } catch (IllegalArgumentException ex) {
            return;
        }
        String normalizedCode = code == null ? null : code.trim().toUpperCase(Locale.ROOT);
        if (normalizedCode == null) {
            return;
        }
        Room room = roomRepository.findByCode(normalizedCode).orElse(null);
        if (room == null || !room.getHostId().equals(hostId)) {
            return;
        }
        if (request == null || request.getFileId() == null) {
            return;
        }
        UUID fileId;
        try {
            fileId = UUID.fromString(request.getFileId());
        } catch (IllegalArgumentException ex) {
            return;
        }
        WorkspaceItem item = workspaceItemRepository.findByIdAndRoomId(fileId, room.getId()).orElse(null);
        if (item == null || item.getType() != WorkspaceItemType.FILE) {
            return;
        }
        String content = request.getContent() == null ? "" : request.getContent();
        EditorUpdate update = new EditorUpdate(fileId.toString(), content, sha256Hex(content), Instant.now());
        messagingTemplate.convertAndSend("/topic/room/" + normalizedCode + "/updates", update);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
