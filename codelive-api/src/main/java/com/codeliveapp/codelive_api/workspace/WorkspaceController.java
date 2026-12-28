package com.codeliveapp.codelive_api.workspace;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.codeliveapp.codelive_api.auth.AuthService;
import com.codeliveapp.codelive_api.workspace.dto.ContentResponse;
import com.codeliveapp.codelive_api.workspace.dto.CreateItemRequest;
import com.codeliveapp.codelive_api.workspace.dto.MoveItemRequest;
import com.codeliveapp.codelive_api.workspace.dto.RenameItemRequest;
import com.codeliveapp.codelive_api.workspace.dto.SaveContentRequest;
import com.codeliveapp.codelive_api.workspace.dto.WorkspaceItemResponse;
import com.codeliveapp.codelive_api.workspace.dto.WorkspaceTreeResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/rooms/{code}/items")
public class WorkspaceController {

    private final WorkspaceService workspaceService;

    public WorkspaceController(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @GetMapping
    public ResponseEntity<WorkspaceTreeResponse> tree(@PathVariable String code, Authentication authentication) {
        return ResponseEntity.ok(workspaceService.tree(requireUserId(authentication), code));
    }

    @PostMapping
    public ResponseEntity<WorkspaceItemResponse> create(
            @PathVariable String code,
            @Valid @RequestBody CreateItemRequest request,
            Authentication authentication) {
        WorkspaceItem item = workspaceService.createItem(requireUserId(authentication), code, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(WorkspaceItemResponse.from(item));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<WorkspaceItemResponse> rename(
            @PathVariable String code,
            @PathVariable UUID id,
            @Valid @RequestBody RenameItemRequest request,
            Authentication authentication) {
        WorkspaceItem item = workspaceService.renameItem(requireUserId(authentication), code, id, request);
        return ResponseEntity.ok(WorkspaceItemResponse.from(item));
    }

    @PostMapping("/{id}/move")
    public ResponseEntity<WorkspaceItemResponse> move(
            @PathVariable String code,
            @PathVariable UUID id,
            @RequestBody MoveItemRequest request,
            Authentication authentication) {
        WorkspaceItem item = workspaceService.moveItem(requireUserId(authentication), code, id, request);
        return ResponseEntity.ok(WorkspaceItemResponse.from(item));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @PathVariable String code,
            @PathVariable UUID id,
            Authentication authentication) {
        workspaceService.deleteItem(requireUserId(authentication), code, id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/content")
    public ResponseEntity<ContentResponse> readContent(
            @PathVariable String code,
            @PathVariable UUID id,
            Authentication authentication) {
        String content = workspaceService.readContent(requireUserId(authentication), code, id);
        return ResponseEntity.ok(new ContentResponse(content));
    }

    @PutMapping("/{id}/content")
    public ResponseEntity<ContentResponse> saveContent(
            @PathVariable String code,
            @PathVariable UUID id,
            @RequestBody SaveContentRequest request,
            Authentication authentication) {
        WorkspaceItem item = workspaceService.saveContent(requireUserId(authentication), code, id, request);
        String content = item.getContent() == null ? "" : item.getContent();
        return ResponseEntity.ok(new ContentResponse(content));
    }

    private static UUID requireUserId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof UUID userId)) {
            throw new AuthService.UnauthorizedException();
        }
        return userId;
    }
}
