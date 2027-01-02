package com.codeliveapp.codelive_api.spectator;

import java.security.Principal;
import java.util.UUID;

public record SpectatorPrincipal(UUID clientSessionId, String roomCode, String nickname) implements Principal {

    @Override
    public String getName() {
        return clientSessionId.toString();
    }
}
