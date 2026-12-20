package com.cards.modules.accounts.auth;

import com.cards.modules.accounts.persistence.Role;
import com.cards.modules.accounts.persistence.UserRepository;
import com.cards.modules.accounts.persistence.Users;

import java.sql.SQLException;
import java.util.Set;

import lombok.AllArgsConstructor;
import org.antlr.v4.runtime.tree.Tree;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Service
@AllArgsConstructor
public class AuthService {
  private static final String EMAIL_ALREADY_REGISTERED = "Этот адрес уже зарегистрирован";
  private static final String USERNAME_ALREADY_REGISTERED = "Этот никнейм уже зарегистрирован";
  private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final AuthenticationManager authenticationManager;
  private final JwtService jwtService;
  private final RefreshTokenService refreshTokens;
  private final CustomUserDetailsService userDetailsService;

  private void checkEmailAndUsernameUnique(String email, String username, Throwable cause) {
    // Сначала проверяем email
    if (userRepository.existsByEmail(email)) {
      throw new IllegalArgumentException(EMAIL_ALREADY_REGISTERED, cause);
    }
    
    // Затем проверяем username
    if (userRepository.existsByUsername(username)) {
      throw new IllegalArgumentException(USERNAME_ALREADY_REGISTERED, cause);
    }
  }

  public StatusResponse register(RegisterRequest request){

    // проверка на уникальность email и username
    checkEmailAndUsernameUnique(request.email(), request.username().strip(), null);

    //
    String passwordHash = passwordEncoder.encode(request.password());

    Users user = new Users(request.email(), request.username().strip(), passwordHash, Role.USER);
    try {
      userRepository.save(user);
    } catch (DataIntegrityViolationException exception) {

      // The repository transaction has rolled back, so this lookup can see a concurrent winner.

      if (exception.getMostSpecificCause() instanceof SQLException sqlException
          && UNIQUE_VIOLATION_SQL_STATE.equals(sqlException.getSQLState())) {
        // Проверяем, какой из двух атрибутов (email или username) уже занят
        checkEmailAndUsernameUnique(request.email(), request.username().strip(), exception);
      }
      throw exception;
    }

    return new StatusResponse(Status.OK);
  }

  @Transactional
  public LoginResponse login(LoginRequest request){
    // Сначала пытаемся аутентифицировать пользователя с использованием username или email
    Authentication authentication = authenticationManager.authenticate(
      new UsernamePasswordAuthenticationToken(request.username(), request.password())
    );
    var userDetails = (CustomUserDetailsService.AccountPrincipal) authentication.getPrincipal();
    Users user = userRepository.findById(userDetails.userId)
        .orElseThrow(() -> new UsernameNotFoundException("Пользователь не найден"));

    String token = jwtService.generateAccessToken(userDetails, user.getId());
    String refreshToken = refreshTokens.issue(user.getId());
    return new LoginResponse(token, "Bearer", refreshToken);
  }

  /** Rotates a refresh token and issues a fresh short-lived access JWT. */
  public LoginResponse refresh(String refreshToken) {
    RefreshTokenService.Rotation rotation = refreshTokens.rotate(refreshToken);
    Users user = userRepository.findById(rotation.userId())
      .orElseThrow(InvalidRefreshTokenException::new);
    UserDetails details = userDetailsService.principal(user);
    String accessToken = jwtService.generateAccessToken(details, user.getId());
    return new LoginResponse(accessToken, "Bearer", rotation.refreshToken());
  }

  /** Ends the login chain of the presented refresh token (current device only). */
  public void logout(String refreshToken) {
    refreshTokens.revokeFamily(refreshToken);
  }
}
