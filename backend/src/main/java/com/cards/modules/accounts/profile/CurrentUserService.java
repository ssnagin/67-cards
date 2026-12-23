package com.cards.modules.accounts.profile;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import com.cards.commons.security.CurrentUserId;
import com.cards.commons.web.NotFoundException;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;

import lombok.RequiredArgsConstructor;

/**
 * Определяет текущего пользователя по JWT.
 * В токене есть стабильный uid; email в subject используется только как резерв
 * для токенов, выданных до появления uid.
 */
@Service
@RequiredArgsConstructor
public class CurrentUserService implements CurrentUserId {

    private final UserRepository userRepository;

    /**
     * Возвращает текущего пользователя из контекста безопасности Spring Security.
     * Приоритет отдаётся стабильному claim {@code uid} из access JWT; email из
     * subject используется только как резерв для токенов, выданных до появления
     * {@code uid}, — после смены email subject устаревает, а uid остаётся прежним.
     *
     * @return сущность текущего пользователя
     * @throws NotFoundException если аутентификация отсутствует, не пройдена
     *                           или пользователь не найден по {@code uid} либо email
     */
    public Users getCurrentUser() {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()) {
            throw new NotFoundException("Пользователь не найден");
        }
        // После смены email subject устаревает, а uid остаётся прежним.
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            Object userId = jwtAuthentication.getToken().getClaim("uid");
            if (userId instanceof Number number) {
                return userRepository.findById(number.longValue())
                    .orElseThrow(() -> new NotFoundException("Пользователь не найден: " + number));
            }
        }
        return userRepository.findByEmail(authentication.getName())
            .orElseThrow(() -> new NotFoundException("Пользователь не найден: " + authentication.getName()));
    }

    /**
     * Возвращает идентификатор текущего пользователя.
     *
     * @return идентификатор из {@link #getCurrentUser()}
     * @throws NotFoundException как в {@link #getCurrentUser()}
     */
    @Override
    public Long getCurrentUserId() {
        return getCurrentUser().getId();
    }
}
