package com.cards.commons.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;

/**
 * Глобальный обработчик исключений для всех REST-контроллеров.
 * Перехватывает доменные и инфраструктурные исключения и преобразует их
 * в единообразные HTTP-ответы с телом {@link ErrorResponse}, содержащим человекочитаемое сообщение.
 *
 * <p>Соответствие исключений и HTTP-статусов:</p>
 * <ul>
 *   <li>{@link IllegalArgumentException} → 409 Conflict — конфликт бизнес-правил (например, дубликат)</li>
 *   <li>{@link AuthenticationException} → 401 Unauthorized — неверные учётные данные</li>
 *   <li>{@code InvalidRefreshTokenException} → 401 Unauthorized — недействительный refresh-токен</li>
 *   <li>{@link NotFoundException} → 404 Not Found — запрашиваемый ресурс не найден</li>
 *   <li>{@link AccessDeniedException} → 403 Forbidden — доступ запрещён</li>
 *   <li>{@link MethodArgumentNotValidException} → 400 Bad Request — ошибка валидации тела запроса</li>
 * </ul>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  /**
   * Обрабатывает {@link IllegalArgumentException} — конфликт бизнес-правил (например, дубликат).
   *
   * @param exception исключение с сообщением о конфликте
   * @return {@link ResponseEntity} со статусом 409 Conflict и описанием ошибки
   */
  @ExceptionHandler (IllegalArgumentException.class)
  public ResponseEntity<ErrorResponse> handleIllegalArgument(
    IllegalArgumentException exception
  ){
    return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(exception.getMessage()));
  }

  /**
   * Обрабатывает ошибки аутентификации Spring Security.
   * Возвращает обобщённое сообщение, не раскрывая причину (безопасность).
   *
   * @param exception исключение аутентификации
   * @return {@link ResponseEntity} со статусом 401 Unauthorized
   */
  @ExceptionHandler(AuthenticationException.class)
  public ResponseEntity<ErrorResponse> handleAuthenticationException(AuthenticationException exception){
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorResponse("Неправильный логин или пароль"));
  }

  /**
   * Обрабатывает недействительный refresh-токен.
   *
   * @param exception исключение с описанием причины недействительности токена
   * @return {@link ResponseEntity} со статусом 401 Unauthorized
   */
  @ExceptionHandler(com.cards.modules.accounts.auth.InvalidRefreshTokenException.class)
  public ResponseEntity<ErrorResponse> handleInvalidRefreshToken(com.cards.modules.accounts.auth.InvalidRefreshTokenException exception){
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorResponse(exception.getMessage()));
  }

  /**
   * Обрабатывает отсутствие запрошенного ресурса.
   *
   * @param exception исключение с сообщением о ненайденном ресурсе
   * @return {@link ResponseEntity} со статусом 404 Not Found
   */
  @ExceptionHandler(NotFoundException.class)
  public ResponseEntity<ErrorResponse> handleNotFound(NotFoundException exception){
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse(exception.getMessage()));
  }

  /**
   * Обрабатывает отказ в доступе (недостаточно прав).
   *
   * @param exception исключение доступа
   * @return {@link ResponseEntity} со статусом 403 Forbidden
   */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException exception){
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorResponse(exception.getMessage()));
  }

  /**
   * Обрабатывает ошибки валидации тела запроса (@Valid).
   * Извлекает первое нарушение и формирует сообщение вида «поле: ошибка».
   *
   * @param exception исключение с результатами валидации
   * @return {@link ResponseEntity} со статусом 400 Bad Request и описанием ошибки
   */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException exception){
    String message = exception.getBindingResult().getFieldErrors().stream()
      .findFirst()
      .map(error -> error.getField() + ": " + error.getDefaultMessage())
      .orElse("Неправильные данные запроса");
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponse(message));
  }

  /**
   * Стандартное тело ошибки API.
   *
   * @param message человекочитаемое описание ошибки
   */
  public record ErrorResponse(String message) {}
}
