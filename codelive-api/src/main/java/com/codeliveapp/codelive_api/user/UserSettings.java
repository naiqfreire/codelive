package com.codeliveapp.codelive_api.user;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "user_settings")
public class UserSettings {

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "preferences", columnDefinition = "jsonb", nullable = false)
    private Map<String, Object> preferences;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserSettings() {
    }

    public UserSettings(UUID userId, Map<String, Object> preferences, Instant updatedAt) {
        this.userId = userId;
        this.preferences = preferences;
        this.updatedAt = updatedAt;
    }

    public UUID getUserId() {
        return userId;
    }

    public Map<String, Object> getPreferences() {
        return preferences;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
