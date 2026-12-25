package com.cards.modules.accounts.persistence;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Сущность учётной записи пользователя (таблица пользователей).
 * Хранит данные для входа (email, username, хеш пароля), роль и метаданные профиля.
 * Пароль никогда не хранится в открытом виде — только его хеш.
 */
@Entity
@Table
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Users {

    /** Первичный ключ записи. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Email учётной записи; обязателен и уникален (используется для входа). */
    @Column(nullable = false, unique = true)
    private String email;

    /** Отображаемое имя пользователя; обязательно, не длиннее 100 символов. */
    @Column(nullable = false, length = 100)
    private String username;

    /** Описание профиля; необязательное, по умолчанию пустая строка, максимум 2000 символов. */
    @Column(nullable = false, length = 2000)
    private String description = "";

    /** Хеш пароля (не открытый пароль). */
    private String passwordHash;

    /** Роль пользователя ({@link Role}); хранится как строка. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    /** Момент создания учётной записи; заполняется автоматически при первом сохранении. */
    @Column(nullable = false)
    private Instant createdAt;

    /**
     * Создаёт нового пользователя с указанными данными входа и ролью.
     * Поле {@code id} и {@code createdAt} заполняются базой данных автоматически.
     *
     * @param email        email учётной записи (уникальный)
     * @param username     отображаемое имя пользователя
     * @param passwordHash хеш пароля (хеширование выполняет сервис)
     * @param role         роль пользователя
     */
    public Users(String email, String username, String passwordHash, Role role) {
        this.email = email;
        this.username = username;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    /**
     * Меняет почту учётной записи.
     * Отдельный метод вместо сеттера, чтобы смена email шла только через сервис с проверкой уникальности.
     *
     * @param email новый email учётной записи
     */
    public void changeEmail(String email) {
        this.email = email;
    }

    /**
     * Обновляет отображаемые данные профиля: имя и описание.
     *
     * @param username    новое отображаемое имя пользователя
     * @param description новое описание профиля
     */
    public void changeProfile(String username, String description) {
        this.username = username;
        this.description = description;
    }

    /**
     * Меняет хеш пароля. Хеширование выполняет сервис, сущность хранит только готовый хеш.
     *
     * @param passwordHash новый хеш пароля
     */
    public void changePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    /**
     * Callback JPA перед первым сохранением: проставляет момент создания записи.
     */
    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
    }
}
