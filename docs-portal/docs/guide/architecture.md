# Архитектура

67 Cards состоит из трёх основных частей:

- **Backend** (`backend/`) — Spring Boot 4, Java 25. Отвечает за аутентификацию (JWT),
  контент (колоды, карточки, категории), мероприятия и живые игровые сессии.
- **Frontend** (`frontend/`) — Nuxt 4 (Vue 3, TypeScript, Tailwind). Интерфейсы ведущего,
  редактор контента, лобби и игровые экраны.
- **Хранилища** — PostgreSQL (основные сущности), MongoDB (колоды/карточки/документы),
  Redis (только кэш списка колод и опубликованных вопросов), S3-совместимое хранилище
  Garage (изображения и видео). Live-состояние комнаты хранится в PostgreSQL.

```mermaid
flowchart LR
  U[Браузер: ведущий / игрок] --> F[Nuxt 4<br/>frontend/]
  F -->|/api/**| B[Spring Boot 4<br/>backend/]
  B --> P[(PostgreSQL)]
  B --> M[(MongoDB)]
  B --> R[(Redis)]
  B --> G[(Garage S3)]
  B --> O[Swagger / OpenAPI]
```

## Модули backend

| Модуль | Назначение |
|---|---|
| `accounts` | Регистрация, вход, refresh/logout, профиль пользователя |
| `content` | Колоды, карточки, категории, режимы игры, доступ |
| `games` | События, лобби, сессии, игровой движок и режимы (quiz, auction, market, jeopardy, case, roulette) |
| `media` | Загрузка и выдача изображений и видео |
| `demo` | Демонстрационные данные |
| `bootstrap` | Конфигурация Spring, Security, JWT, Redis, OpenAPI |
| `commons` | Exception handler и общие web/security-компоненты |

Подробное устройство backend и frontend описано в главах
`docs/architecture/*` репозитория и в разделах Javadoc/TypeDoc этого портала.

## Игровые режимы

Каждый раунд представлен отдельным состоянием (`View`), а действия ведущего и игроков
изменяют его через команды с `roundId` и `commandId`. Повтор команды с тем же
`commandId` идемпотентен; устаревшая ревизия состояния отклоняется.

```mermaid
sequenceDiagram
  participant H as Ведущий (JWT)
  participant B as Backend / PlayService
  participant D as PostgreSQL
  participant P as Игрок (X-Player-Token)
  H->>B: POST /api/sessions/{id}/game/start
  B->>D: создать раунд и ревизию состояния
  B-->>H: View раунда
  loop Опрос состояния (~1 c)
    P->>B: GET /api/lobby/{id}/game (X-Player-Token)
    B-->>P: View раунда
  end
  P->>B: POST /api/lobby/{id}/game/answer (roundId, commandId)
  B->>D: идемпотентная запись ответа
  B-->>P: View с результатом
  H->>B: POST /api/sessions/{id}/game/resolve
  B-->>H: View следующего состояния
```

## Развёртывание

```mermaid
flowchart TB
  subgraph Host["Хост (Docker Compose)"]
    CADDY[Caddy / reverse proxy]
    APP[spring-app :8080]
    FRONT[frontend :3000]
    PG[(PostgreSQL)]
    MG[(MongoDB)]
    RD[(Redis)]
    GR[(Garage S3)]
  end
  CADDY --> APP
  CADDY --> FRONT
  APP --> PG
  APP --> MG
  APP --> RD
  APP --> GR
```
