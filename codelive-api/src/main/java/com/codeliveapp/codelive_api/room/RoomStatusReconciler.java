package com.codeliveapp.codelive_api.room;

import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class RoomStatusReconciler {

    private final RoomRepository roomRepository;
    private final RoomHeartbeatService heartbeatService;

    public RoomStatusReconciler(RoomRepository roomRepository, RoomHeartbeatService heartbeatService) {
        this.roomRepository = roomRepository;
        this.heartbeatService = heartbeatService;
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void reconcile() {
        Instant now = Instant.now();
        for (Room room : roomRepository.findByStatus(RoomStatus.ACTIVE)) {
            if (!heartbeatService.isHeartbeatAlive(room.getCode())) {
                roomRepository.updateStatusIfChanged(room.getId(), RoomStatus.INACTIVE, now);
            }
        }
    }
}
