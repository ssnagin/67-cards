package com.cards.modules.accounts.profile;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

/**
 * Поля необязательные: обновляется только то, что передано.
 */
public record UpdateProfileRequest(
  @Email
  @Size(max = 254)
  String email,

  @Size(min = 8, max = 72)
  String password,

  @Size(max = 100) String username,
  @Size(max = 2000) String description,
  String currentPassword
) {}
