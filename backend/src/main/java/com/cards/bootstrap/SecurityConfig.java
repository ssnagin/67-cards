package com.cards.bootstrap;


import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Конфигурация Spring Security: stateless-аутентификация по JWT, публичные маршруты
 * аутентификации, Swagger и гостевого лобби, а также CORS для опубликованного фронтенда.
 */
@Configuration
public class SecurityConfig {

  /**
   * Настраивает цепочку фильтров безопасности: отключает CSRF и сессии, разрешает
   * Swagger и публичные маршруты лобби/аутентификации, требует JWT для остальных запросов.
   *
   * @param http билдер конфигурации HTTP-безопасности
   * @param jwtAuthenticationConverter конвертер JWT-claims в authorities
   * @param corsConfigurationSource источник CORS-конфигурации
   * @return настроенная цепочка фильтров
   * @throws Exception если не удалось построить цепочку фильтров
   */
  @Bean public SecurityFilterChain securityFilterChain(HttpSecurity http,JwtAuthenticationConverter jwtAuthenticationConverter, CorsConfigurationSource corsConfigurationSource) throws Exception{
    return http
    .cors(cors -> cors.configurationSource(corsConfigurationSource))
    .csrf(csrf -> csrf.disable())
    .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
    .authorizeHttpRequests(auth -> auth.requestMatchers("/api/auth/**").permitAll()
    .requestMatchers(HttpMethod.POST, "/api/lobby/join").permitAll()
    .requestMatchers(HttpMethod.POST, "/api/lobby/{id}/leave").permitAll()
    .requestMatchers(HttpMethod.GET, "/api/lobby/{id}").permitAll()
    .requestMatchers(HttpMethod.GET, "/api/lobby/{id}/game").permitAll()
    .requestMatchers(HttpMethod.GET, "/api/lobby/{id}/game/jeopardy").permitAll()
    .requestMatchers(HttpMethod.GET, "/api/lobby/{id}/game/auction", "/api/lobby/{id}/game/roulette", "/api/lobby/{id}/game/case").permitAll()
    .requestMatchers(HttpMethod.POST, "/api/lobby/{id}/game/auction/bid", "/api/lobby/{id}/game/roulette/bet").permitAll()
    .requestMatchers(HttpMethod.POST, "/api/lobby/{id}/game/jeopardy/ready", "/api/lobby/{id}/game/jeopardy/answer", "/api/lobby/{id}/game/jeopardy/select").permitAll()
    .requestMatchers(HttpMethod.GET, "/api/lobby/{id}/game/images/{imageId}").permitAll()
    .requestMatchers(HttpMethod.POST, "/api/lobby/{id}/game/answer", "/api/lobby/{id}/game/bet").permitAll()
    .requestMatchers("/swagger-ui/**").permitAll()
    .requestMatchers("/swagger-ui.html").permitAll()
    .requestMatchers("/v3/api-docs/**").permitAll()
    .requestMatchers("/v3/api-docs.yaml").permitAll()
    .anyRequest().authenticated()
    )
    .formLogin(formlogin -> formlogin.disable())
    .httpBasic(httpBasic -> httpBasic.disable())
    .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt ->jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
    .build();

  }

  /**
   * Домены приложения разрешены всегда. Свойство app.cors.allowed-origins добавляет другие источники.
   *
   * @param additionalOrigins дополнительные разрешённые CORS-origin
   * @return результат выполнения операции
   */
  @Bean
  public CorsConfigurationSource corsConfigurationSource(
    @Value("${app.cors.allowed-origins:http://localhost:3000}") String additionalOrigins
  ){
    CorsConfiguration configuration = new CorsConfiguration();
    configuration.setAllowedOrigins(Stream.concat(
            Stream.of("https://ssnagin.ssngn.ru", "https://ssnagin.github.io", "https://temp-backend-is.ssngn.ru"),
            Arrays.stream(additionalOrigins.split(",")))
        .map(String::strip)
        .filter(origin -> !origin.isEmpty())
        .distinct()
        .toList());
    configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    configuration.setAllowedHeaders(List.of("*"));
    configuration.setAllowCredentials(true);
    // Cross-origin game actions send JSON and X-Player-Token; cache their preflight instead of
    // paying an extra OPTIONS round trip before every answer, bid or readiness press.
    configuration.setMaxAge(3600L);

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", configuration);
    return source;
  }

  /**
   * Создаёт конвертер, который переносит claim {@code role} из JWT в authorities
   * без добавления префикса {@code ROLE_}.
   *
   * @return конвертер JWT-аутентификации
   */
  @Bean
  public JwtAuthenticationConverter jwtAuthenticationConverter(){
    JwtGrantedAuthoritiesConverter authoritiesConverter = new JwtGrantedAuthoritiesConverter();
    authoritiesConverter.setAuthoritiesClaimName("role");
    authoritiesConverter.setAuthorityPrefix("");
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(authoritiesConverter);
    return converter;

  }

}
