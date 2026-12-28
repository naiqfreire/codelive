package com.codeliveapp.codelive_api.room.dto;

import com.codeliveapp.codelive_api.room.Room;
import com.codeliveapp.codelive_api.room.RoomStatus;

public record RoomLookupResponse(
        String code,
        String name,
        boolean isPrivate,
        RoomStatus status) {

    public static RoomLookupResponse from(Room room) {
        return new RoomLookupResponse(
                room.getCode(),
                room.getName(),
                room.isPrivate(),
                room.getStatus());
    }
}
