package com.cards.bootstrap;

import com.cards.modules.accounts.auth.BcryptSha256PasswordEncoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration 
public class PasswordConfig {
  
  @Bean
  public PasswordEncoder passwordEncoder(){
    return new BcryptSha256PasswordEncoder();
  }
}
