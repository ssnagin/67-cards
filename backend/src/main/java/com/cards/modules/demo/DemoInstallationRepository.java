package com.cards.modules.demo;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Репозиторий маркеров установки демо-контента ({@link DemoInstallation}).
 * Используется {@link DemoData} для поиска единственной записи {@code "default"}
 * и сохранения прогресса установки между запусками приложения.
 */
public interface DemoInstallationRepository extends JpaRepository<DemoInstallation, String> {}
