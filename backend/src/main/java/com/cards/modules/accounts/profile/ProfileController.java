package com.cards.modules.accounts.profile;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cards.modules.accounts.persistence.Users;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class ProfileController {
    private final UserService userService;
    private final CurrentUserService currentUserService;

    // GET /api/users/me вынесен в UserController (возвращает UserResponse с username);
    // здесь остались только операции изменения профиля.

    @PatchMapping("/me")
    public UserResponse update(@Valid @RequestBody UpdateProfileRequest request) {
        Users updated = userService.updateProfile(currentUserService.getCurrentUserId(), request);
        return new UserResponse(updated.getId(), updated.getUsername(), updated.getEmail(), updated.getRole().name(), updated.getDescription());
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> delete() {
        userService.deleteAccount(currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }

}
