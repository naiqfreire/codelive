package com.codeliveapp.codelive_api.workspace.dto;

import java.util.UUID;

import com.codeliveapp.codelive_api.workspace.WorkspaceItemType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class CreateItemRequest {

    @NotBlank
    @Size(max = 255)
    private String name;

    @NotNull
    private WorkspaceItemType type;

    private UUID parentId;

    @Size(max = 20)
    private String extension;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? null : name.trim();
    }

    public WorkspaceItemType getType() {
        return type;
    }

    public void setType(WorkspaceItemType type) {
        this.type = type;
    }

    public UUID getParentId() {
        return parentId;
    }

    public void setParentId(UUID parentId) {
        this.parentId = parentId;
    }

    public String getExtension() {
        return extension;
    }

    public void setExtension(String extension) {
        this.extension = extension;
    }
}
