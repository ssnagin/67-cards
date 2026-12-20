package com.cards.modules.accounts.auth;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;

@Service
public class CustomUserDetailsService  implements UserDetailsService{

  private final UserRepository userRepository;

  public CustomUserDetailsService(UserRepository userRepository){
    this.userRepository = userRepository;
  }

  @Override
  public UserDetails loadUserByUsername(String identifier) {
    // Preserve email login when another account has the same string as its username.
    Users user = userRepository.findByEmail(identifier)
        .or(() -> userRepository.findByUsername(identifier))
        .orElseThrow(() -> new UsernameNotFoundException("Пользователь не найден"));
    return principal(user);
  }

  UserDetails principal(Users user) {
    return new AccountPrincipal(user);
  }

  // Carry the identity whose password Spring checked, even if a login changes.
  static final class AccountPrincipal extends org.springframework.security.core.userdetails.User {
    final Long userId;

    AccountPrincipal(Users user) {
      super(user.getEmail(), user.getPasswordHash(),
          org.springframework.security.core.authority.AuthorityUtils.createAuthorityList(
              "ROLE_" + user.getRole().name()));
      userId = user.getId();
    }
  }
}
