# Отчёт по документации 0.0.1

## Что сделано

- **Swagger/OpenAPI:** подключён `springdoc-openapi-starter-webmvc-ui:3.1.1`, добавлен `OpenApiConfig` с метаданными, каноническими тегами и схемами безопасности `bearerAuth` и `playerToken`. Все **82 операции** получили `summary`, `description`, `@ApiResponses`; публичные lobby-эндпоинты описаны с `X-Player-Token`, защищённые — с `bearerAuth`.
- **Читаемость:** `PlayController` приведён к многострочному оформлению, импортам и пустым строкам без изменения поведения.
- **Портал документации:** `docs-portal/` на VitePress объединяет OpenAPI-разделы, Javadoc backend, TypeDoc frontend, wiki из `docs/` и Mermaid-схемы. Есть `make docs`, `make docs-serve`, Docker-сборка (Nginx на `http://127.0.0.1:4173`) и workflow `.github/workflows/docs.yml` для GitHub Pages с версионированием по тегу.
- **Проверки:** `npm run check:openapi` (82 операции), `npm run check:links` (10 050 внутренних ссылок), `npm run lint`, `npm run build`, `./gradlew compileJava`, `./gradlew javadoc` и Docker-смоук портала.
- **README и docs:** README переписан как витрина репозитория; удалены устаревшие планы (`live-games-plan.md`, `load-testing-2026-12-18.md`, `production-api-diagnostics.md`); wiki-разделы подтягиваются в портал.
- **Javadoc/TSDoc:** задокументированы игровые модели и DTO, правила, режимы, ядро `PlayService`/`LobbyService`/`GameService`, репозитории, кэш, конфигурации bootstrap, сервисы аутентификации и контента; во фронтенде — базовые утилиты, типы, API-клиент, auth-composable и ключевые composables.

## Известные ограничения

- Не все классы и методы backend имеют Javadoc: остаются часть контроллеров, profile/media/demo-модули и отдельные вспомогательные классы.
- Во фронтенде прокомментирована инфраструктурная часть (types, utils, api, auth, content composables), но не все 61 Vue-компонент и 11 страниц.
- `./gradlew test`: 254 теста прошли, 2 пропущены, 1 (`PlayViewQueryCountPostgresTest`) падает на подключении к PostgreSQL (инфраструктура окружения, не изменения документации).

## Как проверить

```bash
make docs        # собрать портал локально
make docs-serve  # собрать Docker-образ и открыть http://127.0.0.1:4173
cd docs-portal && npm run check
```

Версия документации: `0.0.1` (тег `v0.0.1`).
