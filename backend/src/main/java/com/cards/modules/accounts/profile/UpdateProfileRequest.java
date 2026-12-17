package com.cards.modules.accounts.profile;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import java.util.Arrays;

/** Optional profile fields; password arrays are cleared after processing. */
public final class UpdateProfileRequest {
    @Email @Size(max = 254)
    private final String email;
    @Size(min = 8, max = 72)
    private final char[] password;
    @Size(max = 100)
    private final String username;
    @Size(max = 2000)
    private final String description;
    private final char[] currentPassword;

    @JsonCreator
    public UpdateProfileRequest(@JsonProperty("email") String email,
            @JsonProperty(value = "password", access = JsonProperty.Access.WRITE_ONLY) char[] password,
            @JsonProperty("username") String username,
            @JsonProperty("description") String description,
            @JsonProperty(value = "currentPassword", access = JsonProperty.Access.WRITE_ONLY) char[] currentPassword) {
        this.email = email;
        this.password = password;
        this.username = username;
        this.description = description;
        this.currentPassword = currentPassword;
    }

    public String email() { return email; }
    public char[] password() { return password; }
    public String username() { return username; }
    public String description() { return description; }
    public char[] currentPassword() { return currentPassword; }

    public void clearPasswords() {
        if (password != null) Arrays.fill(password, '\0');
        if (currentPassword != null) Arrays.fill(currentPassword, '\0');
    }
}
