package com.codeliveapp.codelive_api.room.dto;

import java.time.Instant;
import java.util.UUID;

import com.codeliveapp.codelive_api.room.Room;
import com.codeliveapp.codelive_api.room.RoomStatus;

public record RoomResponse(
        UUID id,
        String code,
        String name,
        boolean isPrivate,
        RoomStatus status,
        Instant createdAt) {

    public static RoomResponse from(Room room) {
        return new RoomResponse(
                room.getId(),
                room.getCode(),
                room.getName(),
                room.isPrivate(),
                room.getStatus(),
                room.getCreatedAt());
    }
}
