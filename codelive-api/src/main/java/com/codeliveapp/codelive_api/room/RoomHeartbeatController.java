package com.codeliveapp.codelive_api.room;

import java.security.Principal;
import java.util.UUID;

import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.stereotype.Controller;

@Controller
public class RoomHeartbeatController {

    private final RoomHeartbeatService heartbeatService;

    public RoomHeartbeatController(RoomHeartbeatService heartbeatService) {
        this.heartbeatService = heartbeatService;
    }

    @MessageMapping("/room/{code}/heartbeat")
    public void heartbeat(@DestinationVariable String code, Principal principal) {
        UUID hostId = UUID.fromString(principal.getName());
        heartbeatService.heartbeat(hostId, code);
    }
}
