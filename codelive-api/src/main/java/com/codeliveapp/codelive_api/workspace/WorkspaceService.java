package com.codeliveapp.codelive_api.workspace;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.codeliveapp.codelive_api.room.Room;
import com.codeliveapp.codelive_api.room.RoomRepository;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemRepository.WorkspaceItemSummary;
import com.codeliveapp.codelive_api.workspace.dto.CreateItemRequest;
import com.codeliveapp.codelive_api.workspace.dto.MoveItemRequest;
import com.codeliveapp.codelive_api.workspace.dto.RenameItemRequest;
import com.codeliveapp.codelive_api.workspace.dto.SaveContentRequest;
import com.codeliveapp.codelive_api.workspace.dto.WorkspaceItemResponse;
import com.codeliveapp.codelive_api.workspace.dto.WorkspaceTreeResponse;

@Service
public class WorkspaceService {

    static final int MAX_ITEMS_PER_ROOM = 50;
    static final int MAX_LINES_PER_FILE = 5000;
    private static final int MAX_NAME_LENGTH = 255;
    private static final int MAX_EXTENSION_LENGTH = 20;

    public static class InvalidWorkspaceRequestException extends RuntimeException {
    }

    private record ParsedName(String name, String extension) {
    }

    private final RoomRepository roomRepository;
    private final WorkspaceItemRepository workspaceItemRepository;

    public WorkspaceService(
            RoomRepository roomRepository,
            WorkspaceItemRepository workspaceItemRepository) {
        this.roomRepository = roomRepository;
        this.workspaceItemRepository = workspaceItemRepository;
    }

    @Transactional
    public WorkspaceItem createItem(UUID hostId, String rawCode, CreateItemRequest request) {
        Room room = ownedRoom(hostId, rawCode);
        if (workspaceItemRepository.countByRoomId(room.getId()) >= MAX_ITEMS_PER_ROOM) {
            throw new WorkspaceLimitExceededException();
        }
        ParsedName parsed = parseName(request.getType(), request.getName(), request.getExtension());
        UUID parentId = validateParent(request.getParentId(), room.getId());
        List<WorkspaceItemSummary> summaries = workspaceItemRepository.findSummariesByRoomId(room.getId());
        ensureUniqueSibling(
                summaries,
                parentId,
                canonicalKey(request.getType(), parsed.name(), parsed.extension()),
                null);
        Instant now = Instant.now();
        WorkspaceItem item = new WorkspaceItem(
                UUID.randomUUID(),
                room.getId(),
                parentId,
                parsed.name(),
                request.getType(),
                parsed.extension(),
                null,
                now,
                now);
        return persist(item);
    }

    @Transactional(readOnly = true)
    public WorkspaceTreeResponse tree(UUID hostId, String rawCode) {
        Room room = ownedRoom(hostId, rawCode);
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
        return new WorkspaceTreeResponse(items);
    }

    @Transactional
    public WorkspaceItem renameItem(UUID hostId, String rawCode, UUID itemId, RenameItemRequest request) {
        Room room = ownedRoom(hostId, rawCode);
        WorkspaceItem item = requireItem(itemId, room.getId());
        ParsedName parsed = parseName(item.getType(), request.getName(), null);
        List<WorkspaceItemSummary> summaries = workspaceItemRepository.findSummariesByRoomId(room.getId());
        ensureUniqueSibling(
                summaries,
                item.getParentId(),
                canonicalKey(item.getType(), parsed.name(), parsed.extension()),
                item.getId());
        item.setName(parsed.name());
        item.setExtension(parsed.extension());
        item.setUpdatedAt(Instant.now());
        return persist(item);
    }

    @Transactional
    public WorkspaceItem moveItem(UUID hostId, String rawCode, UUID itemId, MoveItemRequest request) {
        Room room = ownedRoom(hostId, rawCode);
        WorkspaceItem item = requireItem(itemId, room.getId());
        UUID targetParentId = request.getParentId();
        if (Objects.equals(targetParentId, item.getParentId())) {
            throw new WorkspaceInvalidMoveException();
        }
        List<WorkspaceItemSummary> summaries = workspaceItemRepository.findSummariesByRoomId(room.getId());
        if (targetParentId != null) {
            if (item.getType() == WorkspaceItemType.FOLDER
                    && isSelfOrDescendant(item.getId(), targetParentId, summaries)) {
                throw new WorkspaceInvalidMoveException();
            }
            WorkspaceItemSummary parent = summaries.stream()
                    .filter(summary -> summary.getId().equals(targetParentId))
                    .findFirst()
                    .orElseThrow(WorkspaceItemNotFoundException::new);
            if (parent.getType() != WorkspaceItemType.FOLDER) {
                throw new InvalidWorkspaceRequestException();
            }
        }
        ensureUniqueSibling(
                summaries,
                targetParentId,
                canonicalKey(item.getType(), item.getName(), item.getExtension()),
                item.getId());
        item.setParentId(targetParentId);
        item.setUpdatedAt(Instant.now());
        return persist(item);
    }

    @Transactional
    public void deleteItem(UUID hostId, String rawCode, UUID itemId) {
        Room room = ownedRoom(hostId, rawCode);
        WorkspaceItem item = requireItem(itemId, room.getId());
        Set<UUID> ids = new HashSet<>();
        ids.add(item.getId());
        if (item.getType() == WorkspaceItemType.FOLDER) {
            List<WorkspaceItemSummary> summaries = workspaceItemRepository.findSummariesByRoomId(room.getId());
            Deque<UUID> queue = new ArrayDeque<>();
            queue.add(item.getId());
            while (!queue.isEmpty()) {
                UUID current = queue.poll();
                for (WorkspaceItemSummary summary : summaries) {
                    if (Objects.equals(summary.getParentId(), current) && ids.add(summary.getId())) {
                        queue.add(summary.getId());
                    }
                }
            }
        }
        workspaceItemRepository.deleteByIdIn(ids);
    }

    @Transactional(readOnly = true)
    public String readContent(UUID hostId, String rawCode, UUID itemId) {
        Room room = ownedRoom(hostId, rawCode);
        WorkspaceItem item = requireItem(itemId, room.getId());
        if (item.getType() != WorkspaceItemType.FILE) {
            throw new WorkspaceNotAFileException();
        }
        return item.getContent() == null ? "" : item.getContent();
    }

    @Transactional
    public WorkspaceItem saveContent(UUID hostId, String rawCode, UUID itemId, SaveContentRequest request) {
        Room room = ownedRoom(hostId, rawCode);
        WorkspaceItem item = requireItem(itemId, room.getId());
        if (item.getType() != WorkspaceItemType.FILE) {
            throw new WorkspaceNotAFileException();
        }
        String content = request.getContent();
        if (content != null && content.split("\n", -1).length > MAX_LINES_PER_FILE) {
            throw new WorkspaceLimitExceededException();
        }
        item.setContent(content);
        item.setUpdatedAt(Instant.now());
        return persist(item);
    }

    private WorkspaceItem persist(WorkspaceItem item) {
        try {
            return workspaceItemRepository.saveAndFlush(item);
        } catch (DataIntegrityViolationException ex) {
            throw new WorkspaceConflictException();
        }
    }

    private Room ownedRoom(UUID hostId, String rawCode) {
        String code = rawCode == null ? null : rawCode.trim().toUpperCase(Locale.ROOT);
        Room room = roomRepository.findByCode(code).orElseThrow(WorkspaceItemNotFoundException::new);
        if (!room.getHostId().equals(hostId)) {
            throw new WorkspaceItemNotFoundException();
        }
        return room;
    }

    private WorkspaceItem requireItem(UUID itemId, UUID roomId) {
        return workspaceItemRepository.findByIdAndRoomId(itemId, roomId)
                .orElseThrow(WorkspaceItemNotFoundException::new);
    }

    private UUID validateParent(UUID parentId, UUID roomId) {
        if (parentId == null) {
            return null;
        }
        WorkspaceItem parent = workspaceItemRepository.findByIdAndRoomId(parentId, roomId)
                .orElseThrow(WorkspaceItemNotFoundException::new);
        if (parent.getType() != WorkspaceItemType.FOLDER) {
            throw new InvalidWorkspaceRequestException();
        }
        return parent.getId();
    }

    private static ParsedName parseName(WorkspaceItemType type, String rawName, String rawExtension) {
        if (rawName == null) {
            throw new InvalidWorkspaceRequestException();
        }
        String full = rawName.trim();
        if (full.isEmpty() || full.length() > MAX_NAME_LENGTH || full.indexOf('/') >= 0 || full.indexOf('\\') >= 0) {
            throw new InvalidWorkspaceRequestException();
        }
        if (type == WorkspaceItemType.FOLDER) {
            return new ParsedName(full, null);
        }
        int dot = full.lastIndexOf('.');
        if (dot >= 0) {
            if (dot == 0 || dot == full.length() - 1) {
                throw new InvalidWorkspaceRequestException();
            }
            String base = full.substring(0, dot);
            String extension = full.substring(dot + 1);
            validateFileName(base, extension);
            return new ParsedName(base, extension);
        }
        String extension = rawExtension == null ? null : rawExtension.trim();
        if (extension != null && extension.isEmpty()) {
            extension = null;
        }
        validateFileName(full, extension);
        return new ParsedName(full, extension);
    }

    private static void validateFileName(String name, String extension) {
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new InvalidWorkspaceRequestException();
        }
        if (extension == null) {
            return;
        }
        if (extension.length() > MAX_EXTENSION_LENGTH
                || extension.indexOf('.') >= 0
                || extension.indexOf('/') >= 0
                || extension.indexOf('\\') >= 0) {
            throw new InvalidWorkspaceRequestException();
        }
    }

    private static String canonicalKey(WorkspaceItemType type, String name, String extension) {
        String display = type == WorkspaceItemType.FILE && extension != null && !extension.isEmpty()
                ? name + "." + extension
                : name;
        return display.toLowerCase(Locale.ROOT);
    }

    private static String canonicalKey(WorkspaceItemSummary summary) {
        return canonicalKey(summary.getType(), summary.getName(), summary.getExtension());
    }

    private static void ensureUniqueSibling(
            List<WorkspaceItemSummary> summaries,
            UUID parentId,
            String key,
            UUID excludeId) {
        for (WorkspaceItemSummary summary : summaries) {
            if (Objects.equals(summary.getParentId(), parentId)
                    && !Objects.equals(summary.getId(), excludeId)
                    && canonicalKey(summary).equals(key)) {
                throw new WorkspaceConflictException();
            }
        }
    }

    private static boolean isSelfOrDescendant(UUID folderId, UUID targetParentId, List<WorkspaceItemSummary> summaries) {
        if (folderId.equals(targetParentId)) {
            return true;
        }
        Map<UUID, UUID> parentById = new HashMap<>();
        for (WorkspaceItemSummary summary : summaries) {
            parentById.put(summary.getId(), summary.getParentId());
        }
        UUID current = targetParentId;
        Set<UUID> visited = new HashSet<>();
        while (current != null && visited.add(current)) {
            if (current.equals(folderId)) {
                return true;
            }
            current = parentById.get(current);
        }
        return false;
    }
}
