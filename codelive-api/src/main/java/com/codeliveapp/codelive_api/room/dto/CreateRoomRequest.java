package com.codeliveapp.codelive_api.room.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class CreateRoomRequest {

    public enum AccessMode {
        PUBLIC,
        PRIVATE
    }

    @NotBlank
    @Size(max = 100)
    private String name;

    @NotNull
    private AccessMode accessMode;

    @Size(min = 8, max = 128)
    private String password;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? null : name.trim();
    }

    public AccessMode getAccessMode() {
        return accessMode;
    }

    public void setAccessMode(AccessMode accessMode) {
        this.accessMode = accessMode;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
