package io.blocktics.users.dto;

import io.blocktics.auth.domain.User;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

public class UserDto {

    private UUID id;
    private String username;
    private String email;
    private String firstName;
    private String lastName;
    private String status;
    private UUID instanceId;
    private UUID organizationId;
    private String locale;
    private String timezone;
    private Map<String, Object> profileData;
    private Map<String, Object> preferences;
    private List<String> roleNames;
    private LocalDateTime createdAt;
    private LocalDateTime lastLoginAt;

    // For create/update forms
    private String newPassword;

    public UserDto() {}

    public static UserDto from(User user) {
        UserDto dto = new UserDto();
        dto.id = user.getId();
        dto.username = user.getUsername();
        dto.email = user.getEmail();
        dto.firstName = user.getFirstName();
        dto.lastName = user.getLastName();
        dto.status = user.getStatus() != null ? user.getStatus().name() : null;
        dto.instanceId = user.getInstance() != null ? user.getInstance().getId() : null;
        dto.organizationId = user.getOrganizationId();
        dto.locale = user.getLocale();
        dto.timezone = user.getTimezone();
        dto.profileData = user.getProfileData();
        dto.preferences = user.getPreferences();
        dto.roleNames = user.getRoles() != null
            ? user.getRoles().stream().map(r -> r.getName()).collect(Collectors.toList())
            : List.of();
        dto.createdAt = user.getCreatedAt();
        dto.lastLoginAt = user.getLastLoginAt();
        return dto;
    }

    public String getFullName() {
        if (firstName == null && lastName == null) return username;
        return (firstName != null ? firstName : "") + " " + (lastName != null ? lastName : "");
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public UUID getInstanceId() { return instanceId; }
    public void setInstanceId(UUID instanceId) { this.instanceId = instanceId; }
    public UUID getOrganizationId() { return organizationId; }
    public void setOrganizationId(UUID organizationId) { this.organizationId = organizationId; }
    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public Map<String, Object> getProfileData() { return profileData; }
    public void setProfileData(Map<String, Object> profileData) { this.profileData = profileData; }
    public Map<String, Object> getPreferences() { return preferences; }
    public void setPreferences(Map<String, Object> preferences) { this.preferences = preferences; }
    public List<String> getRoleNames() { return roleNames; }
    public void setRoleNames(List<String> roleNames) { this.roleNames = roleNames; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public String getNewPassword() { return newPassword; }
    public void setNewPassword(String newPassword) { this.newPassword = newPassword; }
}
