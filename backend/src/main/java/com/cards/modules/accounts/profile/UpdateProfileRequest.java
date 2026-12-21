package com.cards.modules.accounts.profile;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import java.util.Arrays;

/**
 * Необязательные поля профиля. Массивы паролей очищаются после обработки
 * запроса; пароли доступны только для чтения из входного JSON-тела.
 */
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

    /**
     * Создаёт запрос обновления профиля из полей JSON-тела. {@code null}-поле
     * означает, что соответствующий атрибут профиля не изменяется. Массивы
     * паролей не сериализуются в ответ ({@link JsonProperty.Access#WRITE_ONLY})
     * и затираются после обработки запроса.
     *
     * @param email           новый email (проверяется {@link Email}, максимум 254 символа)
     * @param password        новый пароль в виде массива символов (от 8 до 72 символов)
     * @param username        новый никнейм (максимум 100 символов)
     * @param description     новое описание профиля (максимум 2000 символов)
     * @param currentPassword текущий пароль для подтверждения смены email или пароля
     */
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

    /** @return новый email или {@code null}, если поле не передано */
    public String email() { return email; }
    /** @return массив нового пароля (тот же экземпляр, что передан в конструктор); после обработки запроса затирается {@link #clearPasswords()} */
    public char[] password() { return password; }
    /** @return новый никнейм или {@code null}, если поле не передано */
    public String username() { return username; }
    /** @return новое описание профиля или {@code null}, если поле не передано */
    public String description() { return description; }
    /** @return массив текущего пароля для подтверждения или {@code null}, если поле не передано */
    public char[] currentPassword() { return currentPassword; }

    /**
     * Затирает массивы паролей нулевыми символами, чтобы секреты не оставались
     * в куче после обработки запроса. Вызывается контроллером и сервисом в
     * блоках finally, в том числе при ошибках валидации и обновления.
     * Повторный вызов безопасен.
     */
    public void clearPasswords() {
        if (password != null) Arrays.fill(password, '\0');
        if (currentPassword != null) Arrays.fill(currentPassword, '\0');
    }
}
