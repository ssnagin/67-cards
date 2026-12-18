# Архитектура 67 Cards

Полная техническая документация проекта: от продукта и ролей до backend-модулей, хранилищ, живых игр, frontend, API, деплоя, тестов и архитектурных решений.

Документация разбита на последовательные главы. Если ты впервые в проекте — читай по порядку с `01`; если ищешь конкретную тему — используй навигацию ниже.

## Навигация

| # | Документ | О чём |
|---|---|---|
| 01 | [Продукт и контекст](./01-product-and-context.md) | Что такое 67 Cards, роли, сценарии, сущности, стек, общая диаграмма, структура репозитория |
| 02 | [Backend](./02-backend.md) | Модульный монолит, модули/слои, JPA + `JdbcTemplate`, игровой движок, транзакции, безопасность, ошибки |
| 03 | [Хранилища данных](./03-data-storage.md) | PostgreSQL, MongoDB, Redis, Garage: что где лежит, схема, кэши, консистентность, миграции |
| 04 | [Живые игры](./04-live-games.md) | Лобби, сессии, раунды, фазы, поллинг, все режимы (квиз, «Своя игра», рынок, аукцион, кейс, рулетка), рейтинг |
| 05 | [Frontend](./05-frontend.md) | Nuxt SPA, роутинг, `useApi`, auth, компоненты, презентация, редакторы, дизайн-система, Tuna |
| 06 | [API и безопасность](./06-api-and-security.md) | Соглашения API, все группы эндпоинтов, токены, права, CORS/CSP, идемпотентность |
| 07 | [Деплой и эксплуатация](./07-deployment-and-ops.md) | Compose, `credentials.env`, Garage init, Tuna, GitHub Actions, сброс, диагностика проблем |
| 08 | [Тестирование](./08-testing.md) | Backend- и frontend-тесты, Testcontainers, lint/typecheck, чек-листы проверки |
| 09 | [Архитектурные решения](./09-decisions.md) | ADR: почему монолит, почему Postgres+Mongo, ledger, Redis как кэш, Tuna-прокси и др. |
| 10 | [Риски и развитие](./10-risks-and-roadmap.md) | Известные ограничения, техдолг и приоритетные направления развития |

## Кратко о системе

- **Frontend:** Nuxt 4 / Vue 3 / TypeScript / Nuxt UI 2 / Tailwind, SPA (`ssr: false`), `baseURL: /67-cards/`.
- **Backend:** Spring Boot (Java 25), модульный монолит: `accounts`, `content`, `games`, `media`, `commons`, `bootstrap`.
- **Хранилища:**
  - PostgreSQL — пользователи, события/версии, лобби/сессии, раунды, ставки/ответы/результаты, рейтинг, refresh-токены;
  - MongoDB 7 — коллекции, карточки, категории;
  - Redis — кэши (recent decks, published questions), не источник правды;
  - Garage — приватные изображения и видео (S3).
- **Живые игры:** сервер авторитетен; клиенты получают role-aware снимки состояния поллингом; анимации показывают уже сохранённый сервером результат.
- **Презентация `/sessions/:id/display`:** фиксированный холст 1920×1080 с авто-масштабом под любой экран.
- **Локальный показ через Tuna:** наружу пробрасывается только порт фронтенда `3000`; Nuxt проксирует `/api/**` на backend, клиентский плагин добавляет `tuna-skip-browser-warning`.

## Связанные документы репозитория

- [docs/HANDBOOK.md](../HANDBOOK.md) — сквозное руководство по проекту и истории решений.
- [docs/DOCKER.md](../DOCKER.md) — запуск и эксплуатация Docker/Compose, production-деплой.
- [docs/DESIGN.md](../DESIGN.md) и [docs/design/](../design) — продуктовая и визуальная документация.
- [README.md](../../README.md) — быстрый старт и основные команды.
- Контракты живых сессий: [docs/design/jeopardy-session-contract.md](../design/jeopardy-session-contract.md), [market-outcome-video-plan.md](../design/market-outcome-video-plan.md), [case-session-contract.md](../design/case-session-contract.md), [auction-session-contract.md](../design/auction-session-contract.md), [roulette-session.md](../design/roulette-session.md), [frontend-redesign.md](../design/frontend-redesign.md).

## Быстрый старт (кратко)

```bash
# 1. Backend + Postgres + MongoDB + Redis + Garage
docker compose --env-file credentials.env up -d --build

# 2. Frontend
cd frontend
npm ci
npm run dev
```

Подробно про переменные, Garage, Tuna, сброс и диагностику — в [07-deployment-and-ops.md](./07-deployment-and-ops.md).

## Статус и актуальность

Документация составлена по текущему состоянию репозитория. При изменении архитектуры, схемы БД, API, переменных окружения или сценариев запуска обновляй соответствующий раздел этой папки вместе с кодом.
