package com.cards.commons.web;

/**
 * Сущность не найдена. Преобразуется в ответ 404 в GlobalExceptionHandler.
 */
public class NotFoundException extends RuntimeException {

    /**
     * Создаёт исключение «ресурс не найден».
     *
     * @param message человекочитаемое описание ненайденного ресурса
     */
    public NotFoundException(String message) {
        super(message);
    }
}
