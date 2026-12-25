package com.cards.bootstrap;


import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

/**
 * Конфигурация JWT-токенов.
 * Создаёт бины для подписи и проверки JWT-токенов с использованием HMAC-SHA256.
 * Секретный ключ читается из application-свойства {@code app.jwt.secret} в формате Base64.
 */
@Configuration 
public class JwtConfig {
  
  /**
   * Создаёт бин секретного ключа для подписи JWT.
   * Проверяет, что decoded-ключ содержит минимум 32 байта (требование HS256).
   *
   * @param secret Base64-строка с секретным ключом из свойства {@code app.jwt.secret}
   * @return {@link SecretKey} для алгоритма HmacSHA256
   * @throws IllegalArgumentException если ключ содержит менее 32 байт после декодирования
   */
  @Bean
  public SecretKey jwtSecretKey(@Value("${app.jwt.secret}") String secret){
    byte[] keyBytes = Base64.getDecoder().decode(secret);
    if(keyBytes.length <32){
      throw new IllegalArgumentException("JWT secret must contain at least 32 bytes ");
    }
    return new SecretKeySpec(keyBytes, "HmacSHA256");
  }

  /**
   * Создаёт бин кодировщика (энкодера) JWT-токенов.
   * Использует {@link NimbusJwtEncoder} с неизменяемым секретным ключом.
   *
   * @param jwtSecretKey секретный ключ для подписи токенов
   * @return {@link JwtEncoder} для генерации подписанных JWT
   */
  @Bean
  public JwtEncoder jwtEncoder(SecretKey jwtSecretKey){
    return new NimbusJwtEncoder(
      new ImmutableSecret<>(jwtSecretKey)
    );

  }
  /**
   * Создаёт бин декодера JWT-токенов.
   * Использует {@link NimbusJwtDecoder} с тем же секретным ключом и алгоритмом HS256.
   *
   * @param jwtSecretKey секретный ключ для проверки подписи токенов
   * @return {@link JwtDecoder} для верификации и разбора JWT
   */
  @Bean
  public JwtDecoder jwtDecoder(SecretKey jwtSecretKey){
    return NimbusJwtDecoder.withSecretKey(jwtSecretKey).macAlgorithm(MacAlgorithm.HS256).build();
  }
}
