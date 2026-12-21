package com.cards.modules.accounts.profile;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import java.util.Arrays;

/**
 * Необязательные поля профиля. Массивы паролей очищаются после обработки
 * запроса; пароли доступны только для чтения из входного JSON-тела.
 */
@Schema(description = "Необязательные поля профиля: email, пароль, никнейм и описание. Незаполненные поля не изменяются; для смены email или пароля нужен текущий пароль.")
public final class UpdateProfileRequest {
    @Email @Size(max = 254)
    @Schema(description = "Новый email; при изменении требуется currentPassword", example = "maria@example.com")
    private final String email;
    @Size(min = 8, max = 72)
    @Schema(description = "Новый пароль (8–72 символа); передаётся только на запись", example = "secret1234")
    private final char[] password;
    @Size(max = 100)
    @Schema(description = "Новый никнейм (до 100 символов)", example = "maria_ivanova")
    private final String username;
    @Size(max = 2000)
    @Schema(description = "Новое описание профиля (до 2000 символов)", example = "Веду игровые вечера по истории")
    private final String description;
    @Schema(description = "Текущий пароль для подтверждения смены email или пароля", example = "oldSecret123")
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
    public UpdateProfileRequest(
            @JsonProperty("email") @Schema(description = "Новый email; при изменении требуется currentPassword", example = "maria@example.com") String email,
            @JsonProperty(value = "password", access = JsonProperty.Access.WRITE_ONLY) @Schema(description = "Новый пароль (8–72 символа); передаётся только на запись", example = "secret1234") char[] password,
            @JsonProperty("username") @Schema(description = "Новый никнейм (до 100 символов)", example = "maria_ivanova") String username,
            @JsonProperty("description") @Schema(description = "Новое описание профиля (до 2000 символов)", example = "Веду игровые вечера по истории") String description,
            @JsonProperty(value = "currentPassword", access = JsonProperty.Access.WRITE_ONLY) @Schema(description = "Текущий пароль для подтверждения смены email или пароля", example = "oldSecret123") char[] currentPassword) {
        this.email = email;
        this.password = password;
        this.username = username;
        this.description = description;
        this.currentPassword = currentPassword;
    }

    /**
     * Возвращает новый email из запроса.
     *
     * @return новый email или {@code null}, если поле не передано
     */
    @Schema(description = "Новый email; при изменении требуется currentPassword", example = "maria@example.com")
    public String email() { return email; }
    /**
     * Возвращает массив нового пароля.
     *
     * @return массив нового пароля; после обработки запроса затирается {@link #clearPasswords()}
     */
    @Schema(description = "Новый пароль (8–72 символа); передаётся только на запись", example = "secret1234")
    public char[] password() { return password; }
    /**
     * Возвращает новый никнейм из запроса.
     *
     * @return новый никнейм или {@code null}, если поле не передано
     */
    @Schema(description = "Новый никнейм (до 100 символов)", example = "maria_ivanova")
    public String username() { return username; }
    /**
     * Возвращает новое описание профиля.
     *
     * @return новое описание профиля или {@code null}, если поле не передано
     */
    @Schema(description = "Новое описание профиля (до 2000 символов)", example = "Веду игровые вечера по истории")
    public String description() { return description; }
    /**
     * Возвращает массив текущего пароля для подтверждения.
     *
     * @return массив текущего пароля или {@code null}, если поле не передано
     */
    @Schema(description = "Текущий пароль для подтверждения смены email или пароля", example = "oldSecret123")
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
