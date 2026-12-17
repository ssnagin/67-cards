package com.cards.modules.accounts.profile;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ExceptionHandler;
import com.cards.commons.web.GlobalExceptionHandler.ErrorResponse;

import com.cards.modules.accounts.persistence.Users;

import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class ProfileController {
    private final UserService userService;
    private final CurrentUserService currentUserService;
    private final Validator validator;

    private static class InvalidProfile extends RuntimeException {
        InvalidProfile(String message) { super(message); }
    }

    // GET /api/users/me вынесен в UserController (возвращает UserResponse с username);
    // здесь остались только операции изменения профиля.

    @PatchMapping("/me")
    public UserResponse update(@RequestBody UpdateProfileRequest request) {
        // Validate inside the cleanup boundary, including failed validation and authentication.
        try {
            var violations = validator.validate(request);

            if (!violations.isEmpty()) {
                var violation = violations.iterator().next();
                throw new InvalidProfile(violation.getPropertyPath() + ": " + violation.getMessage());
            }

            Users updated = userService.updateProfile(currentUserService.getCurrentUserId(), request);
            return new UserResponse(updated.getId(), updated.getUsername(), updated.getEmail(), updated.getRole().name(), updated.getDescription());

        } finally {
            request.clearPasswords();
        }
    }

    @ExceptionHandler(InvalidProfile.class)
    public ResponseEntity<ErrorResponse> invalidProfile(InvalidProfile error) {
        return ResponseEntity.badRequest().body(new ErrorResponse(error.getMessage()));
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> delete() {
        userService.deleteAccount(currentUserService.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }

}
