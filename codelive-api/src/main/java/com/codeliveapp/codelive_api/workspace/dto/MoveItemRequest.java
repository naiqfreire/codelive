package com.codeliveapp.codelive_api.workspace.dto;

import java.util.UUID;

public class MoveItemRequest {

    private UUID parentId;

    public UUID getParentId() {
        return parentId;
    }

    public void setParentId(UUID parentId) {
        this.parentId = parentId;
    }
}
