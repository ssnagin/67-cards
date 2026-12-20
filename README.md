# 67 Cards

[![Backend CI](https://github.com/ssnagin/67-cards/actions/workflows/backend.yml/badge.svg)](https://github.com/ssnagin/67-cards/actions/workflows/backend.yml)
[![Frontend CI](https://github.com/ssnagin/67-cards/actions/workflows/frontend.yml/badge.svg)](https://github.com/ssnagin/67-cards/actions/workflows/frontend.yml)
[![Docs](https://github.com/ssnagin/67-cards/actions/workflows/docs.yml/badge.svg)](https://github.com/ssnagin/67-cards/actions/workflows/docs.yml)
![Java](https://img.shields.io/badge/Java-25-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-brightgreen)
![Nuxt](https://img.shields.io/badge/Nuxt-4-00DC82)
![License](https://img.shields.io/badge/license-MIT-blue)

Платформа для викторин и интерактивных мероприятий: ведущий собирает колоды карточек и
события, а участники подключаются к живым игровым сессиям и соревнуются в реальном времени.

**Документация:** [портал](https://ssnagin.github.io/67-cards/) · [Swagger UI](http://127.0.0.1:16768/swagger-ui/index.html) · [HANDBOOK](docs/HANDBOOK.md) · [архитектура](docs/architecture/README.md)

## Возможности

- **Контент:** колоды, карточки с форматированным текстом и изображениями, категории, импорт и экспорт.
- **Мероприятия:** этапы, настройки игровых механик, публикация и запуск лобби.
- **Живые игры:** квиз, аукцион, рынок прогнозов, «Своя игра», кейс и рулетка.
- **Два интерфейса:** панель ведущего и мобильный экран игрока с подключением по ссылке.
- **Аккаунты:** JWT-аутентификация, refresh-токены, профили и аватары.
- **Медиа:** загрузка изображений и видео в S3-совместимое хранилище Garage.

## Стек

| Слой | Технологии |
|---|---|
| Backend | Java 25, Spring Boot 4.1, Spring Security (JWT), Spring Data JPA, MongoDB, Redisson, Flyway |
| Frontend | Nuxt 4, Vue 3, TypeScript, Tailwind CSS, NuxtAuth |
| Хранилища | PostgreSQL, MongoDB, Redis, Garage (S3) |
| Инфраструктура | Docker Compose, Caddy, GitHub Actions |

```mermaid
flowchart LR
  U[Ведущий / игрок] --> F[Nuxt 4<br/>frontend/]
  F -->|/api/**| B[Spring Boot 4<br/>backend/]
  B --> P[(PostgreSQL)]
  B --> M[(MongoDB)]
  B --> R[(Redis)]
  B --> G[(Garage S3)]
```

## Быстрый старт

Нужны Docker и Docker Compose. Для режима разработки фронтенда также Node.js 24+ и npm.

```bash
# 1. Настройки окружения
[ -f credentials.env ] || cp credentials.env.example credentials.env
openssl rand -base64 32   # вставь результат в JWT_SECRET в credentials.env

# 2. Backend + PostgreSQL + MongoDB + Redis
docker compose --env-file credentials.env up -d --build spring-app

# 3. Frontend (в другом терминале, с автообновлением)
cd frontend && npm ci && npm run dev
```

- Приложение: <http://127.0.0.1:3000/67-cards/>
- API: <http://127.0.0.1:16768>
- Swagger UI: <http://127.0.0.1:16768/swagger-ui/index.html>

В `credentials.env` заполни `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB` и `JWT_SECRET`.
При повторных запусках сохраняй параметры уже созданной БД и ключ.

## Документация

Единый портал документации собирается из Javadoc backend, TypeDoc frontend, OpenAPI-снимка
и wiki-разделов из `docs/`:

```bash
make docs          # собрать статический портал
make docs-serve    # собрать Docker-образ и поднять http://127.0.0.1:4173
make docs-clean    # очистить сгенерированные артефакты
```

Версия документации берётся из тега (`v0.0.1` / `docs-v0.0.1`) и публикуется на GitHub Pages
workflow [docs.yml](.github/workflows/docs.yml). Текущая версия — `0.0.1`.

- [HANDBOOK](docs/HANDBOOK.md) — сквозное руководство по продукту и архитектуре.
- [Архитектура](docs/architecture/README.md) — главы по backend, данным, live-играм, frontend и эксплуатации.
- [Docker](docs/DOCKER.md) — запуск, подключения, IDE и production-развёртывание.
- [Дизайн](docs/DESIGN.md) — UI-кит, экраны и визуальные правила.

## Разработка

### Пересобрать только backend

```bash
docker compose --env-file credentials.env build spring-app &&
docker compose --env-file credentials.env up -d --no-deps --no-build spring-app
docker compose --env-file credentials.env logs --tail=100 spring-app
```

### Тесты и проверки

```bash
# Backend
cd backend && ./gradlew test

# Frontend
cd frontend && npm run lint && npm run build

# Документация
cd docs-portal && npm run docs:build && npm run check
```

### Просмотр баз данных

Adminer (PostgreSQL), Compooss (MongoDB) и Zedis Web (Redis) запускаются отдельным Compose-файлом:

```bash
docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.db-tools.yml up -d adminer compooss zedis
```

- PostgreSQL — <http://127.0.0.1:8081/>
- MongoDB — <http://127.0.0.1:8082/>
- Redis — <http://127.0.0.1:8083/>

Порты задаются через `ADMINER_PORT`, `COMPOOSS_PORT` и `ZEDIS_PORT`. Подробнее — в
[HANDBOOK](docs/HANDBOOK.md) и [DOCKER](docs/DOCKER.md).

### Остановка

```bash
docker compose --env-file credentials.env stop
```

Для остановки отдельного Docker-фронтенда: `docker stop 67-cards-frontend-local`.
`down -v` удаляет тома с данными.

## Структура репозитория

```text
backend/          Spring Boot API, игровой движок, миграции, тесты
frontend/         Nuxt 4 приложение (ведущий, игрок, редактор)
docs/             Архитектура, дизайн, ER, HANDBOOK, Docker
docs-portal/      VitePress-портал документации (Javadoc + OpenAPI + TypeDoc + wiki)
deploy/           Конфигурация развёртывания
scripts/          Вспомогательные скрипты
load-tests/       Нагрузочные сценарии k6
```

## Безопасность и лицензия

- Не коммить `credentials.env`, `.env*`, `*.pem` и другие секреты.
- [SECURITY.md](SECURITY.md) — материалы аудита безопасности и рекомендации.
- Проект распространяется по лицензии [MIT](LICENSE).
