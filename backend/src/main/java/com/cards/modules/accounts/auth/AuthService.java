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
  private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final AuthenticationManager authenticationManager;
  private final JwtService jwtService;

  public StatusResponse register(RegisterRequest request){

    // проверка на почту

    if (userRepository.existsByEmail(request.email())){
      throw new IllegalArgumentException(EMAIL_ALREADY_REGISTERED);
    }

    //
    String passwordHash = passwordEncoder.encode(request.password());

    Users user = new Users(request.email(), request.username().strip(), passwordHash, Role.USER);
    try {
      userRepository.save(user);
    } catch (DataIntegrityViolationException exception) {

      // The repository transaction has rolled back, so this lookup can see a concurrent winner.

      if (exception.getMostSpecificCause() instanceof SQLException sqlException
          && UNIQUE_VIOLATION_SQL_STATE.equals(sqlException.getSQLState())
          && userRepository.existsByEmail(request.email())) {
        throw new IllegalArgumentException(EMAIL_ALREADY_REGISTERED, exception);
      }
      throw exception;
    }

    return new StatusResponse(Status.OK);
  }

  @Transactional(readOnly = true)
  public LoginResponse login(LoginRequest request){
    Authentication authentication = authenticationManager.authenticate(
      new UsernamePasswordAuthenticationToken(request.email(), request.password())
    );
    UserDetails userDetails = (UserDetails) authentication.getPrincipal();
    Users user = userRepository.findByEmail(userDetails.getUsername())
      .orElseThrow(() -> new UsernameNotFoundException("Пользователь не найден: " + userDetails.getUsername()));
    String token = jwtService.generateAccessToken(userDetails, user.getId());
    return new LoginResponse(token,"Bearer");
  }
}
