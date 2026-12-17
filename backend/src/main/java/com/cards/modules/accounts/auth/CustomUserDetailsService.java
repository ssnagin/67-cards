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
  public UserDetails loadUserByUsername(String email){
    Users user = userRepository.findByEmail(email).orElseThrow(()->new UsernameNotFoundException("Пользователь не найден: " + email));
    return org.springframework.security.core.userdetails.User
    .withUsername(user.getEmail())
    .password(user.getPasswordHash())
    .roles(user.getRole().name())
    .build();
  }

  
}
