package com.codeliveapp.codelive_api.workspace;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkspaceItemRepository extends JpaRepository<WorkspaceItem, UUID> {

    List<WorkspaceItem> findByRoomId(UUID roomId);

    List<WorkspaceItem> findByRoomIdAndParentId(UUID roomId, UUID parentId);

    Optional<WorkspaceItem> findByIdAndRoomId(UUID id, UUID roomId);

    long countByRoomId(UUID roomId);

    Optional<WorkspaceItem> findByIdAndRoomIdAndType(UUID id, UUID roomId, WorkspaceItemType type);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from WorkspaceItem i where i.id in :ids")
    int deleteByIdIn(@Param("ids") Collection<UUID> ids);

    @Query("""
            select i.id as id, i.parentId as parentId, i.name as name, i.type as type,
                   i.extension as extension, i.createdAt as createdAt, i.updatedAt as updatedAt
            from WorkspaceItem i
            where i.roomId = :roomId
            """)
    List<WorkspaceItemSummary> findSummariesByRoomId(@Param("roomId") UUID roomId);

    interface WorkspaceItemSummary {

        UUID getId();

        UUID getParentId();

        String getName();

        WorkspaceItemType getType();

        String getExtension();

        Instant getCreatedAt();

        Instant getUpdatedAt();
    }
}
