package com.codeliveapp.codelive_api.workspace.dto;

import java.time.Instant;
import java.util.UUID;

import com.codeliveapp.codelive_api.workspace.WorkspaceItem;
import com.codeliveapp.codelive_api.workspace.WorkspaceItemType;

public record WorkspaceItemResponse(
        UUID id,
        UUID parentId,
        String name,
        WorkspaceItemType type,
        String extension,
        Instant createdAt,
        Instant updatedAt) {

    public static WorkspaceItemResponse from(WorkspaceItem item) {
        return new WorkspaceItemResponse(
                item.getId(),
                item.getParentId(),
                item.getName(),
                item.getType(),
                item.getExtension(),
                item.getCreatedAt(),
                item.getUpdatedAt());
    }
}
