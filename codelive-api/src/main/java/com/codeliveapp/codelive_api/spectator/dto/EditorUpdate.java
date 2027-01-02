package com.codeliveapp.codelive_api.spectator.dto;

import java.time.Instant;

public record EditorUpdate(String fileId, String content, String checksum, Instant timestamp) {
}
