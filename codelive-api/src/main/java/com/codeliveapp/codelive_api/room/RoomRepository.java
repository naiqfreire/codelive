package com.codeliveapp.codelive_api.room;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoomRepository extends JpaRepository<Room, UUID> {

    Optional<Room> findByCode(String code);

    boolean existsByCode(String code);

    List<Room> findByHostIdOrderByCreatedAtDesc(UUID hostId);

    List<Room> findByStatus(RoomStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Room r set r.status = :status, r.updatedAt = :now where r.id = :id and r.status <> :status")
    int updateStatusIfChanged(@Param("id") UUID id, @Param("status") RoomStatus status, @Param("now") Instant now);
}
