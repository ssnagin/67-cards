package com.cards;

import org.springframework.boot.autoconfigure.SpringBootApplication;

import org.springframework.boot.SpringApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Точка входа бэкенд-приложения «67 cards».
 * Аннотация {@code @SpringBootApplication} включает автоконфигурацию Spring Boot,
 * сканирование компонентов и конфигурацию зависимостей.
 * {@code @EnableScheduling} активирует поддержку отложенных и повторяющихся задач.
 */
@SpringBootApplication
@EnableScheduling
public class App {
  /**
   * Запускает Spring Boot-приложение.
   *
   * @param args аргументы командной строки, передаваемые в приложение
   */
  public static void main(String[] args){
    SpringApplication.run(App.class, args);
  }
}
