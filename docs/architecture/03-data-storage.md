# 03. Хранилища данных

> Раздел описывает, где и как 67 Cards хранит данные: PostgreSQL, MongoDB, Redis и Garage (S3), — а также границы согласованности между ними. Все утверждения сверены с текущим кодом, `backend/src/main/resources/db/migration/V1__baseline.sql`, конфигурацией Compose и документацией репозитория.

## 1. Зачем четыре хранилища

В системе четыре хранилища с разной ролью. **Источником правды** для транзакционной части (пользователи, мероприятия, версии, сессии, раунды, ставки, ответы, журнал баллов) является PostgreSQL; **MongoDB** хранит редактируемый контент коллекций; **Redis** — только восстанавливаемый кэш; **Garage** — приватные бинарные медиафайлы. Backend — модульный монолит Spring Boot, который обращается к хранилищам напрямую.

| Хранилище | Технология / запуск | Роль | Что хранит | Почему именно здесь |
|---|---|---|---|---|
| **PostgreSQL** | `postgres:18.6-alpine3.24`, том `postgres_data`, порт `127.0.0.1:5432` | Транзакционное ядро, источник правды | `users`, `refresh_tokens`, `events`, черновики и опубликованные версии мероприятий всех шести режимов, `game_sessions`, `session_players`, `game_rounds`, все таблицы действий/ставок/ответов/результатов, ledger баллов `game_score_entries`, ручные корректировки, снимки рангов, броски лидера, метаданные видео `market_video_assets`, `demo_installation` | Нужны строгая целостность, внешние ключи, транзакции, блокировки строк (`SELECT … FOR UPDATE`), уникальные ограничения и идемпотентность, серверное время `clock_timestamp()`, каскадные удаления |
| **MongoDB** | `mongo:7`, том `mongo_data`, порт `127.0.0.1:27017`, БД `cards` | Гибкий документный контент | Коллекции `decks`, `cards`, `deck_categories` | Контент карточек — вложенное дерево блоков (Tiptap/legacy), варианты ответов, категории и порядок; документная модель удобнее реляционной для редактора. Публикация копирует нужный контент в неизменяемый снимок PostgreSQL |
| **Redis** | `redis:8.10.1-alpine`, контейнер `redis_container`, том `./redis_data`, порт `127.0.0.1:6379`, конфиг `redis.conf` | Кэш, **не источник правды** | Два типа ключей: первая страница списка коллекций `cards:recent-decks:v1:<ownerId>` и опубликованный вопрос `cards:published-question:v1:<questionId>` | Сократить повторные чтения MongoDB/PostgreSQL при частом опросе. Любой ключ можно потерять без потери данных: он пересобирается из основного хранилища |
| **Garage** | `dxflrs/garage:v2.6.0`, режим `--single-node`, конфиг `garage.toml`, тома `garage_meta`/`garage_data`, порт `127.0.0.1:3900` | Приватное S3-хранилище медиа | Изображения WebP (`<scope>/<uuid>.webp`) и видео раскрытия рынка MP4 (`events/<eventId>/videos/<uuid>.mp4`) | Файлы бинарные и крупные (до 10 МиБ изображения, до 50 МиБ видео); в PostgreSQL/MongoDB хранятся только идентификаторы и метаданные. Доступ к файлам — только через backend с проверкой прав |

```mermaid
flowchart LR
    subgraph Backend["Spring Boot backend"]
        Accounts["accounts<br/>Auth / User / Profile"]
        Content["content<br/>Deck / Card / Access"]
        Games["games<br/>GameService / LobbyService / PlayService"]
        Media["media<br/>ImageStorage / MarketVideoStorage"]
    end

    PG[("PostgreSQL 18<br/>транзакционное ядро,<br/>источник правды")]
    MG[("MongoDB 7<br/>decks, cards,<br/>deck_categories")]
    RD[("Redis 8<br/>кэш, Redisson")]
    GR[("Garage v2.6.0<br/>S3, бакет cards-images")]

    Accounts -->|JPA / JdbcTemplate| PG
    Content -->|Spring Data MongoDB| MG
    Content -->|advisory lock, инвалидация кэша| PG
    Content -->|кэш первой страницы| RD
    Games -->|JdbcTemplate + EntityManager| PG
    Games -->|кэш опубликованных вопросов| RD
    Games -->|чтение карточек при публикации| MG
    Media -->|AWS SDK S3, path-style| GR
    Content -->|идентификаторы изображений| GR
    Games -->|стриминг медиа после проверки прав| GR
```

Разделение репозиториев задано явно в `backend/src/main/java/com/cards/bootstrap/RepositoryConfig.java`: JPA-репозитории — `UserRepository`, `DemoInstallationRepository`; Mongo-репозитории — `CardRepository`, `DeckRepository`. Игровые сервисы работают с PostgreSQL в основном через `JdbcTemplate`, а для снимков рангов и чтения типа опубликованного этапа — через `EntityManager`/Hibernate в той же транзакции (`PlayService`, `PlayRepository`, `RankingSnapshotRepository`, `PublishedStage`).

---

## 2. PostgreSQL — транзакционное ядро

### 2.1 Подключение, Flyway и правило миграций

- Параметры: `spring.datasource.url=jdbc:postgresql://${DB_HOST:localhost}:${POSTGRES_PORT:5432}/${POSTGRES_DB:cards_db}`, пользователь/пароль из env (`POSTGRES_USER`, `POSTGRES_PASSWORD`), `spring.jpa.open-in-view=false`, `spring.jpa.hibernate.ddl-auto=validate` (`backend/src/main/resources/application.properties`). Hibernate только проверяет соответствие сущностей схеме, но не меняет её.
- Схемой управляет **Flyway**. В `backend/src/main/resources/db/migration/` в текущем репозитории находится единственный файл `V1__baseline.sql` — схлопнутый baseline (дамп PostgreSQL 18.6), включающий все домены: аккаунты, контент-ссылки, мероприятия, лобби, живые игры всех шести режимов и refresh-токены. В нём **58 таблиц** (включая `refresh_tokens`, `demo_installation`, `users`).
- В шапке `V1__baseline.sql` зафиксировано правило: **после применения файл нельзя редактировать**; любые изменения схемы оформляются новыми миграциями `V2__*.sql`, `V3__*.sql` и т. д. (комментарий в `application.properties` и `V1__baseline.sql`). Объекты создаются без указания схемы — Flyway применяет их к схеме, выбранной конфигурацией.
- Исторические заметки (включая `PLAN_DB.md` и архивные ссылки на удалённый `docs/live-games-plan.md`) описывают цепочки V2–V5, `V32__case.sql` и `db/legacy-migration`; этих файлов в текущем дереве нет. Актуальна единая история с `V1__baseline.sql`.

### 2.2 Домены таблиц и ER верхнего уровня

Все 58 таблиц сгруппированы по назначению:

| Домен | Таблицы | Назначение |
|---|---|---|
| Аккаунты и служебное | `users`, `refresh_tokens`, `demo_installation` | Пользователи, скользящие refresh-токены (только SHA-256 хеши), маркер установки демо-данных |
| Мероприятия: корень | `events` | Черновик-мероприятие: владелец, название, ревизия, ссылка на опубликованную версию |
| Черновики (`event_draft_*`) | `event_game_settings`, `event_dynamic_balance`, `event_rank_modifiers`, `event_draft_stages`, `event_draft_quiz_settings`, `event_draft_market_settings`, `event_draft_jeopardy_settings`, `event_draft_jeopardy_categories`, `event_draft_jeopardy_prices`, `event_draft_auction_settings`, `event_draft_auction_lots`, `event_draft_case_settings`, `event_draft_case_sectors`, `event_draft_roulette_settings`, `event_draft_roulette_sectors`, `event_draft_roulette_multipliers` | Изменяемый конструктор сценария: этапы, настройки каждого режима, лоты, секторы, категории и цены |
| Опубликованные версии (`event_version_*`) | `event_versions`, `event_version_game_settings`, `event_version_dynamic_balance`, `event_version_rank_modifiers`, `event_version_stages`, `event_version_quiz_settings`, `event_version_market_settings`, `event_version_jeopardy_settings`, `event_version_jeopardy_categories`, `event_version_jeopardy_questions`, `event_version_questions`, `event_version_options`, `event_version_auction_settings`, `event_version_auction_lots`, `event_version_case_settings`, `event_version_case_sectors`, `event_version_roulette_settings`, `event_version_roulette_sectors`, `event_version_roulette_multipliers` | Неизменяемый снимок сценария на момент публикации; вопросы/ответы в `jsonb`, варианты и параметры — отдельными строками |
| Сессии и участники | `game_sessions`, `session_players` | Запуск мероприятия (лобби/игра), приглашение, код, игроки, токены игроков |
| Раунды и действия режимов | `game_rounds`, `game_quiz_answers`, `game_market_bets`, `game_market_reveals`, `game_jeopardy_presses`, `game_jeopardy_answers`, `game_jeopardy_selectors`, `game_jeopardy_votes`, `game_auction_rounds`, `game_auction_bids`, `game_case_results`, `game_roulette_bets` | Состояние раунда и подтверждённые действия игроков/ведущего |
| Баллы, корректировки, рейтинг | `game_score_entries`, `game_manual_adjustments`, `game_round_rank_snapshot`, `game_leader_draws` | Неизменяемый журнал начислений (ledger), аудит ручных правок, снимок рангов на старте раунда, результат броска кубика лидера |
| Медиа-метаданные | `market_video_assets` | Метаданные загруженных видео раскрытия рынка (принадлежат мероприятию) |

```mermaid
erDiagram
    USERS ||--o{ REFRESH_TOKENS : "имеет"
    USERS ||--o{ EVENTS : "владеет"
    USERS ||--o{ SESSION_PLAYERS : "аккаунт игрока (SET NULL)"
    USERS ||--o{ GAME_MANUAL_ADJUSTMENTS : "автор"

    EVENTS ||--o{ EVENT_VERSIONS : "опубликованные снимки"
    EVENTS ||--o{ EVENT_DRAFT_STAGES : "черновик"
    EVENTS ||--o{ MARKET_VIDEO_ASSETS : "видео"
    EVENT_VERSIONS ||--o{ EVENT_VERSION_STAGES : "этапы снимка"
    EVENT_VERSION_STAGES ||--o{ EVENT_VERSION_QUESTIONS : "вопросы"
    EVENT_VERSION_QUESTIONS ||--o{ EVENT_VERSION_OPTIONS : "варианты"
    EVENT_VERSION_STAGES ||--o{ EVENT_VERSION_JEOPARDY_CATEGORIES : "категории"
    EVENT_VERSION_STAGES ||--o{ EVENT_VERSION_AUCTION_LOTS : "лоты"
    EVENT_VERSION_STAGES ||--o{ EVENT_VERSION_CASE_SECTORS : "секторы"
    EVENT_VERSION_STAGES ||--o{ EVENT_VERSION_ROULETTE_SECTORS : "сектора рулетки"

    EVENTS ||--o{ GAME_SESSIONS : "запуски версии"
    EVENT_VERSIONS ||--o{ GAME_SESSIONS : "версия запуска"
    GAME_SESSIONS ||--o{ SESSION_PLAYERS : "участники"
    GAME_SESSIONS ||--o{ GAME_ROUNDS : "раунды"
    GAME_SESSIONS ||--o{ GAME_SCORE_ENTRIES : "ledger"
    GAME_SESSIONS ||--o{ GAME_MANUAL_ADJUSTMENTS : "корректировки"

    GAME_ROUNDS ||--o{ GAME_QUIZ_ANSWERS : "ответы"
    GAME_ROUNDS ||--o{ GAME_MARKET_BETS : "ставки"
    GAME_ROUNDS ||--o| GAME_MARKET_REVEALS : "старт видео"
    GAME_ROUNDS ||--o{ GAME_JEOPARDY_PRESSES : "Готов"
    GAME_ROUNDS ||--o{ GAME_JEOPARDY_ANSWERS : "оценки"
    GAME_ROUNDS ||--o{ GAME_JEOPARDY_VOTES : "голоса"
    GAME_ROUNDS ||--o| GAME_JEOPARDY_SELECTORS : "выбор в очередь"
    GAME_ROUNDS ||--o| GAME_AUCTION_ROUNDS : "лот раунда"
    GAME_ROUNDS ||--o{ GAME_CASE_RESULTS : "результаты кейса"
    GAME_ROUNDS ||--o{ GAME_ROULETTE_BETS : "ставки"
    GAME_ROUNDS ||--o{ GAME_ROUND_RANK_SNAPSHOT : "ранги на старте"
    GAME_ROUNDS ||--o| GAME_LEADER_DRAWS : "бросок лидера"

    SESSION_PLAYERS ||--o{ GAME_SCORE_ENTRIES : "записи баллов"
    GAME_AUCTION_ROUNDS ||--o{ GAME_AUCTION_BIDS : "ставки лота"
    EVENT_VERSION_AUCTION_LOTS ||--o{ GAME_AUCTION_ROUNDS : "лот"
    EVENT_VERSION_CASE_SECTORS ||--o{ GAME_CASE_RESULTS : "сектор"
    EVENT_VERSION_QUESTIONS ||--o{ GAME_ROUNDS : "вопрос раунда"
```

> MongoDB-коллекции (`decks`, `cards`, `deck_categories`) намеренно не связаны FK с PostgreSQL: связь только логическая — `decks.ownerId = users.id`, `cards.deckId = decks.id`, `deck_categories.deckId = decks.id`, а опубликованные версии хранят строковые ссылки `source_deck_id`, `image_id`. Подробнее — в разделах 3 и 6.

### 2.3 Пользователи, refresh-токены, демо

**`users`**: `id bigint GENERATED BY DEFAULT AS IDENTITY`, `email varchar(255) UNIQUE NOT NULL`, `password_hash varchar(255)` (nullable — поддерживаются старые/безпарольные записи), `role varchar(255)` с CHECK `USER|ADMIN`, `created_at timestamptz`, `username varchar(100)`, `description varchar(2000) DEFAULT ''`. Пароли хранятся как `bcrypt_sha256` (см. `BcryptSha256PasswordEncoder`), не в открытом виде.

**`refresh_tokens`** (добавлена в конце `V1__baseline.sql`): `id uuid PK`, `user_id bigint REFERENCES users(id) ON DELETE CASCADE`, `token_hash bytea NOT NULL UNIQUE` (SHA-256 от непрозрачного токена; сам токен не хранится), `family_id uuid NOT NULL`, `created_at timestamptz DEFAULT now()`, `expires_at timestamptz`, `revoked_at timestamptz`, `replaced_by uuid REFERENCES refresh_tokens(id) ON DELETE SET NULL`. Индексы: `(user_id, family_id)`, `(expires_at)`.

Логика (`RefreshTokenService`):
- вход создаёт токен в новой `family_id`; TTL задаётся `app.jwt.refresh-token-ttl` (по умолчанию `P30D`);
- `rotate` под блокировкой строки `SELECT … FOR UPDATE`: если токен отозван или уже заменён (`replaced_by IS NOT NULL`) — это повторное использование, отзывается всё семейство; если истёк — строка отзывается; иначе вставляется новый токен того же семейства, старый помечается `revoked_at` и `replaced_by = newId`;
- `revokeFamily` отзывает цепочку по предъявленному токену; `revokeAllForUser` — при смене пароля;
- `@Scheduled` очистка `purgeExpired` каждые 6 часов удаляет токены с `expires_at < now() - 1 day` или `revoked_at < now() - 30 days`.

**`demo_installation`**: `name varchar(32) PK`, `user_id bigint UNIQUE REFERENCES users(id) ON DELETE CASCADE`, `deck_id varchar(24)` (Mongo ObjectId), `event_id uuid UNIQUE NOT NULL`, `completed boolean DEFAULT false NOT NULL`. Маркер возобновляемой установки демо-аккаунта `demo@example.invalid` (включается `DEMO_ENABLED=true`); не имеет FK на `events`.

### 2.4 Мероприятия: черновик (`event_*`) и опубликованная версия (`event_version_*`)

Ключевая парадигма: **мероприятие → версия → запуск**. `events` — корень черновика; `event_versions` — неизменяемый снимок; `game_sessions` всегда ссылается на конкретную версию (`event_id, event_version_id, event_revision`).

**`events`**: `id uuid PK`, `owner_id bigint REFERENCES users(id) ON DELETE CASCADE`, `title varchar(200)`, `revision bigint > 0`, `updated_at timestamptz`, `published_version_id uuid`, `published_revision bigint`. Ограничения: `(published_version_id IS NULL) = (published_revision IS NULL)`, `published_revision <= revision`, `revision > 0`. Внешний ключ `event_published_version_fk (id, published_version_id, published_revision) → event_versions(event_id, id, revision)` объявлен `DEFERRABLE INITIALLY DEFERRED` — позволяет в одной транзакции вставить версию и обновить указатель. Индекс `events_owner_updated_idx (owner_id, updated_at DESC, id)`.

**Черновик** (`event_draft_*` и настройки события):
- `event_game_settings (event_id PK → events CASCADE)`: `initial_balance 0..1 000 000`, `auto_advance_enabled`, `auto_advance_delay 3..120 (default 10)`.
- `event_dynamic_balance (event_id PK → events CASCADE)`: `enabled`, `reduction_enabled`, `lead_threshold_percent 0..1e9` (nullable; CHECK требует непустой порог при `reduction_enabled`), `reduction_faces 1..6 (default 1)`.
- `event_rank_modifiers (event_id, position 1..3) PK → event_dynamic_balance(event_id) CASCADE`: `leader_penalty 0..100`, `trailing_bonus 0..100`.
- `event_draft_stages (event_id, id) PK → events CASCADE`, `position ≥ 0`, `type ∈ {QUIZ, MARKET, JEOPARDY, AUCTION, CASE, ROULETTE}`, `title varchar(200)`, `deck_id text` (ссылка на MongoDB-коллекцию); UNIQUE `(event_id, position)`.
- Настройки этапов по типам (все с PK `(event_id, stage_id)` и FK `(event_id, stage_id) → event_draft_stages(event_id, id) ON DELETE CASCADE`): `event_draft_quiz_settings` (seconds, points, speed_bonus, wrong_penalty), `event_draft_market_settings` (question, outcome_a/b, seconds, min_bet, max_bet, allow_change, show_pool, no_winners(+amount), no_bets(+amount), image_id, preset_outcome, video_id), `event_draft_jeopardy_settings` (seconds, wrong_penalty, answer_mode, manual_bonus_percent, selection_mode, vote_close_mode), `event_draft_auction_settings` (seconds, minimum_step, extension_seconds, close_mode, step_type, dispute_method, no_bid_action), `event_draft_case_settings` (launch_mode), `event_draft_roulette_settings` (seconds, min_bet, max_bet).
- Дочерние коллекции: `event_draft_auction_lots` (PK `(event_id, stage_id, id)`, UNIQUE `(event_id, stage_id, position)`, FK на `event_draft_auction_settings`), `event_draft_case_sectors` (PK `(event_id, stage_id, id)`, FK на `event_draft_case_settings`), `event_draft_roulette_sectors` (PK `(event_id, stage_id, number 0..36)`, FK на `event_draft_roulette_settings`), `event_draft_roulette_multipliers` (PK `(event_id, stage_id, kind)`, `kind ∈ NUMBER|RED|BLACK|EVEN|ODD`, `multiplier numeric(8,2) 0..1000`), `event_draft_jeopardy_categories` (PK `(event_id, stage_id, id)`, UNIQUE `(event_id, stage_id, position)`, `deck_id` непустой), `event_draft_jeopardy_prices` (PK `(event_id, stage_id, category_id, source_card_id)`, `points 1..1e6`, FK на категорию).
- `event_draft_market_settings` содержит `video_id` с FK `(event_id, video_id) → market_video_assets(event_id, id)` — видео должно принадлежать тому же мероприятию.

**Опубликованная версия**:
- `event_versions (id uuid PK, event_id uuid → events CASCADE, revision > 0, title, created_at)`; UNIQUE `(event_id, id, revision)`.
- `event_version_game_settings`, `event_version_dynamic_balance`, `event_version_rank_modifiers` — копии общих настроек с ключом `version_id → event_versions(id) CASCADE` (модификаторы рангов ссылаются на `event_version_dynamic_balance(version_id)`).
- `event_version_stages (id uuid PK, version_id → event_versions CASCADE, position, title, type, seconds > 0 default 30, points ≥ 0 default 100)`; UNIQUE `(version_id, position)`.
- Настройки режимов версии имеют PK `stage_id → event_version_stages(id) CASCADE`; в отличие от черновика, `seconds` (и `points` у QUIZ) хранятся в самой `event_version_stages`, а не в таблицах настроек режима. Исключений нет: длительность QUIZ, MARKET, JEOPARDY, AUCTION и ROULETTE лежит в `event_version_stages.seconds`, а `event_version_quiz_settings` содержит только `speed_bonus` и `wrong_penalty`. У `CASE` этап создаётся с `seconds=60`, `points=0`, а фактический запуск использует общий 6-секундный отсчёт (см. `GameService.publishStage`).
- `event_version_questions (id uuid PK, stage_id → stages CASCADE, position, question jsonb NOT NULL, answer jsonb NOT NULL, image_id uuid, source_deck_id varchar(24), answer_rule text DEFAULT 'ANY' CHECK (ANY|ALL))`; UNIQUE `(stage_id, id)`, `(stage_id, position)`.
- `event_version_options (question_id → questions CASCADE, position, text, correct boolean)`; PK `(question_id, position)`.
- `event_version_jeopardy_categories (id uuid PK, stage_id → stages CASCADE, position, title)`; UNIQUE `(stage_id, id)`, `(stage_id, position)`. `event_version_jeopardy_questions (question_id uuid PK, stage_id, category_id, points 1..1e6)`; FK `(stage_id, category_id) → categories` и `(stage_id, question_id) → event_version_questions(stage_id, id)`, оба CASCADE.
- `event_version_auction_lots (id uuid PK, stage_id → stages CASCADE, position, title, description, reward, start_price ≥ 0, image_id)`, UNIQUE `(stage_id, id)`, `(stage_id, position)`.
- `event_version_case_sectors (id uuid PK, stage_id → event_version_case_settings(stage_id) CASCADE, position, title 1..200, weight 0..1e6, kind POINTS|PERCENT, amount, min_percent, max_percent)` с CHECK согласованности полей эффекта.
- `event_version_roulette_sectors (stage_id, number 0..36, weight 0..1e6)` PK `(stage_id, number)`; `event_version_roulette_multipliers (stage_id, kind, multiplier numeric(8,2) 0..1000)` PK `(stage_id, kind)` — оба FK на `event_version_roulette_settings(stage_id) CASCADE`.

**Роли и жизненный цикл (`GameService`)**:
1. `list/get` собирают черновик из `events` + `event_game_settings` + `event_dynamic_balance` + `event_rank_modifiers` + `event_draft_stages` и дочерних таблиц (несколько запросов, включая пакетные выборки для JEOPARDY/JEOPARDY-категорий, AUCTION, ROULETTE, CASE).
2. `save`:
   - `revision = 0` — создание: `INSERT INTO events … ON CONFLICT (id) DO NOTHING`; при успешной вставке создаются настройки и этапы. Повтор с тем же `id` и идентичным содержимым (нормализованные этапы, настройки, баланс) возвращает существующий черновик; иначе `409` «Идентификатор мероприятия уже занят».
   - `revision > 0` — `lockDraft`: `SELECT revision FROM events WHERE id=? AND owner_id=? FOR UPDATE`; при несовпадении ревизии — `409` «Черновик уже изменён…». Затем `UPDATE events SET revision = revision + 1`, обновление настроек, `DELETE FROM event_draft_stages WHERE event_id=?` (каскадно удаляются настройки и дочерние строки) и повторная вставка всех этапов с новыми позициями.
   - Валидация `checkStages`: типы этапов, уникальность id этапов, параметры MARKET (политики, preset, video требует preset), CASE (1–50 секторов, веса, эффекты), ROULETTE (37 весов, 5 коэффициентов, сумма весов > 0, лимиты ставок), AUCTION (лоты, уникальные id), JEOPARDY (категории, уникальные карточки в категории).
3. `publish(id, owner, revision)`:
   - `lockDraft` (та же проверка ревизии); если `publishedRevision == revision` и это не `publishFresh`, возвращает черновик без создания новой версии;
   - запрещает пустой сценарий; берёт `pg_advisory_xact_lock(hashtextextended(deckId, 674321))` для всех коллекций (в отсортированном порядке `TreeSet`, чтобы избежать взаимоблокировок с редактором карточек);
   - вставляет новую `event_versions`, копии настроек, затем для каждого этапа создаёт **новые UUID** этапа, вопросов, вариантов, категорий, лотов и секторов (идентификаторы черновика не переиспользуются) — это и есть независимый неизменяемый снимок;
   - для QUIZ и JEOPARDY читает карточки из MongoDB через `AccessService` (доступ на чтение) и `CardService.list`, преобразует `Card` → `QuizQuestion` (вопрос/ответ — блоки документов, варианты — строки `event_version_options`); карточки с медиа-блоками (`image`, `file`, `fileId`, `url`) публиковать нельзя — исключение «Публикация карточек с вложениями пока недоступна», но отдельный `Card.imageId` сохраняется в `image_id` и `source_deck_id`;
   - для JEOPARDY: если у этапа задан `deckId`, коллекция должна быть типа `JEOPARDY`, все карточки распределены по категориям, хотя бы одна категория непуста; стоимость берётся из `card.points` (по умолчанию 100). Поддерживается и «ручной» набор категорий с `prices` (старый формат), где коллекция категории имеет тип `QUIZ` или `JEOPARDY` и стоимости перечислены явно;
   - MARKET: вопрос и исходы непустые, исходы различаются без учёта регистра/пробелов; копируются `video_id`, `preset_outcome`, `image_id`;
   - обновляет `events.published_version_id/revision` (отложенный FK срабатывает на коммите).
4. `publishFresh` (используется `LobbyService.open`) — тот же `publish`, но всегда создаёт новую версию, даже если ревизия не менялась. Так каждая новая комната получает собственный снимок.
5. `delete(event)` — `DELETE FROM events WHERE id=? AND owner_id=?`; каскадно удаляются версии, черновик, `market_video_assets`, сессии и вся игровая история (см. каскады ниже).

**Важно:** `event_version_*` в приложении не обновляются и не удаляются поштучно; изменение черновика не влияет на уже опубликованную версию и идущую игру. При этом изображения не копируются в версию — вопрос хранит `image_id` и `source_deck_id` (Mongo-идентификатор коллекции), а файл остаётся в Garage под scope `decks/<source_deck_id>`.

### 2.5 Сессии, лобби, игроки

**`game_sessions`**: `id uuid PK`, `event_id`, `event_version_id`, `event_revision` — составной FK `(event_id, event_version_id, event_revision) → event_versions(event_id, id, revision) ON DELETE CASCADE`; `join_code varchar(6)` CHECK `^[0-9]{6}$` UNIQUE; `invite_id uuid` UNIQUE; `status text` CHECK `LOBBY|EXPIRED|CLOSED|RUNNING|FINISHED`; `created_at`, `expires_at` (CHECK `expires_at > created_at`), `auto_advance_seconds integer` (nullable, CHECK 3..120), `auto_advance_delay integer DEFAULT 10` (CHECK 3..120). Индексы: `game_sessions_event_version_idx (event_id, event_version_id)` и частичный уникальный `game_sessions_open_version_idx (event_version_id) WHERE status='LOBBY'` — не более одного открытого лобби на версию.

**`session_players`**: `id uuid PK`, `session_id → game_sessions(id) ON DELETE CASCADE`, `name varchar(80)` CHECK непустое после `btrim`, `seat smallint` CHECK 1..30, `token_hash bytea` CHECK `octet_length = 32` (SHA-256 токена игрока), `join_request_id uuid`, `kicked_at timestamptz`, `left_at timestamptz`, `user_id bigint → users(id) ON DELETE SET NULL` (аккаунт или `NULL` для гостя). Ограничения: UNIQUE `(session_id, join_request_id)`, UNIQUE `(session_id, token_hash)`, частичный уникальный `session_players_active_seat_idx (session_id, seat) WHERE kicked_at IS NULL AND left_at IS NULL`, частичный уникальный `session_players_session_user_idx (session_id, user_id) WHERE user_id IS NOT NULL` (один аккаунт — одна строка игрока в сессии, даже если он выходил). При удалении аккаунта `user_id` обнуляется, а имя, место и токен игрока остаются.

### 2.6 Раунды и таблицы действий режимов

**`game_rounds`**: `id uuid PK`, `session_id → game_sessions(id) ON DELETE CASCADE`, `stage_id → event_version_stages(id) ON DELETE CASCADE`, `question_id uuid → event_version_questions(id) ON DELETE CASCADE` (nullable), `sequence_no integer ≥ 0`, `phase text` CHECK `BOARD|PREPARING|OPEN|AWAIT_RESULT|RESULT`, `opened_at timestamptz NOT NULL`, `deadline timestamptz`, `result integer` CHECK `0..36`, `result_at timestamptz`. UNIQUE `(session_id, sequence_no)`. Частичные индексы: `game_rounds_open_deadline (deadline, session_id) WHERE phase='OPEN'` и `game_rounds_preparing_opened (opened_at, session_id) WHERE phase='PREPARING'`. Текущий раунд сессии определяется как строка с максимальным `sequence_no`.

| Таблица | Первичный ключ / уникальность | Ключевые поля и смысл |
|---|---|---|
| `game_quiz_answers` | PK `(round_id, player_id)`; FK round → `game_rounds` CASCADE, player → `session_players` | `option_position` (первый выбранный), `option_positions integer[]`, `received_at`, `correct boolean` (nullable для старых записей); один ответ на игрока |
| `game_market_bets` | PK `(round_id, player_id, outcome)` | `outcome ∈ {0,1}`, `amount ≥ 0`, `revision > 0`; строка обновляется через upsert, `revision` растёт на 1 и служит оптимистической блокировкой ставки |
| `game_market_reveals` | PK `round_id` | `started_at` (по умолчанию `clock_timestamp()`); факт запуска видео раскрытия; защищён от повтора `ON CONFLICT DO NOTHING` |
| `game_jeopardy_presses` | PK `(round_id, player_id)`; UNIQUE `(round_id, position)`; `position` 1..30 | `received_at` — серверное время приёма «Готов»; позиция в очереди |
| `game_jeopardy_answers` | PK `(round_id, player_id)` | `option_position` (nullable в ручном режиме), `option_positions[]`, `correct NOT NULL`; фиксирует оценку/ответ игрока и выводит его из очереди |
| `game_jeopardy_selectors` | PK `round_id` | `player_id` — кто выбрал вопрос в режиме `ROUND_ROBIN` (используется для расчёта следующего по месту) |
| `game_jeopardy_votes` | PK `(round_id, player_id)` | `question_id → event_version_questions(id) ON DELETE CASCADE`; один голос за вопрос в раунде |
| `game_auction_rounds` | PK `round_id → game_rounds CASCADE`; UNIQUE `(stage_id, lot_id)`; FK `(stage_id, lot_id) → event_version_auction_lots(stage_id, id) ON DELETE CASCADE` | `winner_id → session_players`, `winning_bid`; CHECK `(winner_id IS NULL) = (winning_bid IS NULL)`; один лот не разыгрывается дважды в одном этапе |
| `game_auction_bids` | PK `id uuid` (это `commandId` клиента) | `round_id → game_auction_rounds CASCADE`, `player_id`, `amount ≥ 0`, `accepted_at DEFAULT clock_timestamp()`; индекс `(round_id, amount DESC)` |
| `game_case_results` | PK `(round_id, player_id)` | `sector_id → event_version_case_sectors(id) ON DELETE CASCADE`, `percent` (nullable), `base_amount`, `amount` (итоговое изменение после модификатора); одна запись на игрока |
| `game_roulette_bets` | PK `id uuid` (это `commandId` клиента) | `round_id → game_rounds CASCADE`, `player_id`, `kind ∈ NUMBER|RED|BLACK|EVEN|ODD`, `number 0..36` (только для NUMBER), `amount > 0`; CHECK согласованности `kind` и `number`; индекс `(round_id, player_id)` |

**`market_video_assets`**: `id uuid PK`, `event_id → events(id) ON DELETE CASCADE`, `duration_ms integer` CHECK `1..300000`, `size_bytes bigint` CHECK `1..52428800`, UNIQUE `(event_id, id)`. Строка создаётся после успешной загрузки и проверки видео в Garage (`MarketVideoStorage.upload`). Удаление мероприятия каскадно удаляет метаданные, но не файл в Garage.

### 2.7 Ledger баллов, корректировки, рейтинг и бросок лидера

**Баланс не хранится отдельной колонкой** — это сумма записей журнала `game_score_entries` по `(session_id, player_id)` (`SELECT coalesce(sum(amount),0) …`). Отдельной таблицы «балансы» нет намеренно, чтобы она не расходилась с журналом.

**`game_score_entries`** — неизменяемый журнал (append-only; UPDATE/DELETE в коде отсутствуют):
- колонки: `session_id → game_sessions(id) ON DELETE CASCADE`, `player_id → session_players(id)`, `round_id → game_rounds(id) ON DELETE CASCADE`, `kind text`, `amount bigint`;
- CHECK `kind ∈ {INITIAL, QUIZ, MARKET, MANUAL, JEOPARDY, LEADER_DRAW, AUCTION, ROULETTE, CASE}`;
- CHECK согласованности `round_id`: `INITIAL` — `round_id IS NULL`; `QUIZ/MARKET/JEOPARDY/LEADER_DRAW/AUCTION/ROULETTE/CASE` — `round_id IS NOT NULL`; `MANUAL` — допускается `NULL` (корректировка вне раунда) или id текущего раунда;
- индексы: `game_score_entries_session_player_idx (session_id, player_id)`; частичные уникальные индексы, защищающие от повторного начисления:
  - `game_score_initial_once (session_id, player_id) WHERE kind='INITIAL'`;
  - `game_score_round_once (round_id, player_id, kind) WHERE kind IN ('QUIZ','MARKET')`;
  - `game_score_jeopardy_once (round_id, player_id) WHERE kind='JEOPARDY'`;
  - `game_score_leader_draw_once (round_id) WHERE kind='LEADER_DRAW'`;
  - `game_score_roulette_once (round_id, player_id) WHERE kind='ROULETTE'`.
- Для `CASE` и `AUCTION` отдельных частичных уникальных индексов нет; защита от дублей обеспечивается первичными ключами `game_case_results (round,player)` / единственным переходом раунда в `RESULT` и блокировкой сессии (см. раздел 6). Все вставки идут через `INSERT … ON CONFLICT DO NOTHING` (`PlayRepository.score`), поэтому при повторе строка молча игнорируется.

**`game_manual_adjustments`**: `id uuid PK` (равно `commandId` клиента), `session_id → game_sessions(id) ON DELETE CASCADE`, `player_id → session_players(id)`, `author_id bigint → users(id)` (ведущий-владелец), `amount bigint` CHECK `amount <> 0`, `reason varchar(500)` CHECK непустая после `btrim`, `created_at timestamptz DEFAULT clock_timestamp()`. Индекс `(session_id, created_at, id)`. Запись неизменяема: исправление вносится новой корректировкой; API чтения — `GET /api/sessions/{id}/game/adjustments`.

**`game_round_rank_snapshot`**: `round_id → game_rounds CASCADE`, `player_id → session_players`, `leader_rank > 0`, `trailing_rank > 0`; PK `(round_id, player_id)`. Снимок считается на старте раунда через `RankingSnapshotRepository` (Hibernate): для игроков сессии с `kicked_at IS NULL` суммы баллов сравниваются попарно, равные балансы получают одинаковый ранг с пропусками (как SQL `RANK`); существующие строки не перезаписываются; после вставки вызывается `flush()`, чтобы последующие JDBC-запросы в той же транзакции видели данные.

**`game_leader_draws`**: `round_id PK → game_rounds CASCADE`, `player_id → session_players`, `face integer` CHECK `1..6`, `applied boolean`, `balance_before bigint`, `balance_after bigint`. Одна запись на раунд (бросок сохраняется даже при `applied = false`).

### 2.8 Внешние ключи и каскады

В `V1__baseline.sql` 84 внешних ключа: **64 `ON DELETE CASCADE`**, **2 `ON DELETE SET NULL`** (`session_players.user_id → users`, `refresh_tokens.replaced_by → refresh_tokens`) и 18 без действия (по умолчанию `NO ACTION`). Основные закономерности:

- **Аккаунт:** `users` ← `events` (CASCADE), `refresh_tokens` (CASCADE), `demo_installation` (CASCADE), `session_players.user_id` (SET NULL), `game_manual_adjustments.author_id` (NO ACTION — но корректировки принадлежат сессиям мероприятий этого же владельца и удаляются каскадом через `events → game_sessions → game_manual_adjustments`).
- **Мероприятие → версии → этапы → контент:** всё `event_draft_*`, `event_version_*`, `market_video_assets` удаляются каскадом от `events`. Удаление события каскадно удаляет и `game_sessions`, и всю игровую историю.
- **Игровая сессия:** `game_sessions` → `session_players`, `game_rounds`, `game_score_entries`, `game_manual_adjustments` — CASCADE; `game_rounds` → все дочерние таблицы раундов (`game_*`) и `game_round_rank_snapshot`, `game_leader_draws`, `game_auction_rounds` → `game_auction_bids` — CASCADE.
- **Ссылки на опубликованный контент из игровых таблиц** (`game_rounds.stage_id/question_id`, `game_auction_rounds(stage_id, lot_id)`, `game_case_results.sector_id`, `game_jeopardy_votes.question_id`) получили **`ON DELETE CASCADE`** в исправлении `7f2f2d8` («hz»): ранее при удалении снимка версии удаление могло блокироваться ссылками из игровой истории. Затронуты пять FK:
  1. `game_auction_rounds (stage_id, lot_id) → event_version_auction_lots(stage_id, id)`;
  2. `game_case_results.sector_id → event_version_case_sectors(id)`;
  3. `game_jeopardy_votes.question_id → event_version_questions(id)`;
  4. `game_rounds.question_id → event_version_questions(id)`;
  5. `game_rounds.stage_id → event_version_stages(id)`.
- **Ссылки на игроков** (`player_id`, `winner_id`, `respondent` и т. п. в `game_*`) — без каскада (NO ACTION). Поэтому строки `session_players` физически не удаляются: выход фиксируется `left_at`, исключение — `kicked_at`, а история ставок/ответов/баллов продолжает ссылаться на игрока. Это согласуется с тем, что удаление сессии сначала каскадно удаляет дочерние раунды/записи, а затем самих игроков.
- **`game_manual_adjustments.player_id`** и **`game_score_entries.player_id`** также NO ACTION; при удалении сессии обе таблицы удаляются по `session_id` CASCADE, а раунды и записи раундов — по `round_id`/`session_id`.

### 2.9 Сводка индексов и уникальных ограничений

Помимо первичных ключей и UNIQUE-ограничений таблиц (перечислены выше), в baseline явно созданы:

| Индекс | Таблица | Назначение |
|---|---|---|
| `events_owner_updated_idx (owner_id, updated_at DESC, id)` | `events` | Список мероприятий владельца |
| `game_sessions_event_version_idx (event_id, event_version_id)` | `game_sessions` | Поиск сессий по мероприятию/версии |
| `game_sessions_open_version_idx` (UNIQUE, `WHERE status='LOBBY'`) | `game_sessions` | Одно открытое лобби на версию |
| `session_players_active_seat_idx` (UNIQUE, `WHERE kicked_at IS NULL AND left_at IS NULL`) | `session_players` | Уникальность активного места 1..30 |
| `session_players_session_user_idx` (UNIQUE, `WHERE user_id IS NOT NULL`) | `session_players` | Один аккаунт — один игрок в сессии |
| `game_rounds_open_deadline (deadline, session_id) WHERE phase='OPEN'` | `game_rounds` | Поиск просроченных открытых раундов |
| `game_rounds_preparing_opened (opened_at, session_id) WHERE phase='PREPARING'` | `game_rounds` | Поиск раундов, готовых открыться |
| `game_auction_bids_round_idx (round_id, amount DESC)` | `game_auction_bids` | Лидер и история ставок лота |
| `game_roulette_bets_round_player (round_id, player_id)` | `game_roulette_bets` | Ставки игрока в раунде |
| `game_manual_adjustments_session_idx (session_id, created_at, id)` | `game_manual_adjustments` | Журнал корректировок сессии |
| `game_score_entries_session_player_idx (session_id, player_id)` | `game_score_entries` | Подсчёт баланса и выборка изменений раунда |
| Частичные UNIQUE из раздела 2.7 | `game_score_entries` | Идемпотентность начислений |
| `refresh_tokens_user_family_idx`, `refresh_tokens_expires_at_idx` | `refresh_tokens` | Отзыв семейства и очистка истёкших |

### 2.10 Публикация и неизменяемость: итог

1. Черновик — изменяемая часть с оптимистической ревизией (`events.revision` + `FOR UPDATE`); он не участвует в игре напрямую.
2. Публикация создаёт новую строку `event_versions` и полный набор строк `event_version_*`, **перегенерируя UUID** этапов, вопросов, категорий, лотов и секторов; контент из MongoDB копируется в `jsonb`/строки PostgreSQL и после этого не зависит от исходных карточек.
3. `events.published_version_id` указывает на последний опубликованный снимок; новая публикация не меняет старые версии, на которые уже ссылаются сессии.
4. Лобби при открытии всегда вызывает `publishFresh`, создавая новый снимок даже при неизменном черновике; при этом старые открытые лобби того же владельца либо переиспользуются (если это то же мероприятие), либо требуют явного `replaceExisting` и закрываются (`CLOSED`).

---

## 3. MongoDB

### 3.1 Подключение и коллекции

- URI: `spring.mongodb.uri=${SPRING_MONGODB_URI:mongodb://localhost:27017/cards}` (в Spring Boot 4 используется `spring.mongodb.*`); в Compose — `mongodb://mongo:27017/cards`, образ `mongo:7` (MongoDB 8 не используется из-за проблемы tcmalloc на ARM64 Raspberry Pi 5).
- `spring.data.mongodb.auto-index-creation=true` — индексы из `@Indexed` создаются при старте приложения.
- Один экземпляр MongoDB без replica set: многодокументные транзакции MongoDB в текущей конфигурации недоступны; гарантируется только атомарность отдельного документа.

| Коллекция | Java-класс | Индексы | Назначение |
|---|---|---|---|
| `decks` | `com.cards.modules.content.deck.Deck` (`@Document(collection="decks")`, `@TypeAlias("com.cards.content.deck.Deck")`) | `@Indexed ownerId` | Коллекция карточек/набор |
| `cards` | `com.cards.modules.content.card.Card` (`@TypeAlias("com.cards.content.card.Card")`) | `@Indexed deckId` | Карточки коллекции (документ на карточку) |
| `deck_categories` | `com.cards.modules.content.deck.DeckCategory` (record, `@Document(collection="deck_categories")`) | `@Indexed deckId` | Категории коллекции «Своя игра» |

`@TypeAlias` сохраняет прежние значения `_class` в документах после переноса пакетов (`com.cards.content.deck.Deck` и т. д.), поэтому старые документы читаются без миграции. `CardSide` (`@TypeAlias("com.cards.content.card.CardSide")`) и `ContentBlock` (`@TypeAlias("com.cards.content.card.ContentBlock")`) также сохраняют `_class` во вложенных документах.

### 3.2 Документная структура

**`decks`**:
- `id` — MongoDB ObjectId в виде строки (24 hex);
- `ownerId` — `Long`, идентификатор `users.id` из PostgreSQL (не FK, проверяется приложением через `AccessService`);
- `title`, `description`, `isPublic` (в JSON также `isPublic` благодаря `@JsonProperty`), `createdAt`, `updatedAt`;
- `type` — `NORMAL | QUIZ | JEOPARDY` (по умолчанию `NORMAL`);
- `categoryOrder` — список id категорий (порядок категорий в одном документе; у старых коллекций может отсутствовать).

**`cards`**:
- `id`, `deckId` (ссылка на `decks.id`);
- `front`, `back` — `CardSide { List<ContentBlock> blocks }`;
- `quizOptions: List<String>`, `correctOption: Integer` (legacy), `correctOptions: List<Integer>` (несколько правильных; `null` означает старую одиночную форму), `answerRule: "ANY" | "ALL"` (в БД/валидации; по умолчанию в коде публикации — `ANY`, если не `ALL`);
- `categoryId` — id категории из `deck_categories` (проверяется, что категория принадлежит той же коллекции);
- `points: Integer` 1..1 000 000 — стоимость вопроса «Своей игры»;
- `imageId` — UUID строкой (изображение карточки в Garage, scope `decks/<deckId>`);
- `position` — порядок карточки (может отсутствовать у старых); `depth` 0..64 — вложенность.
- `categoryIdPresent`, `imageIdPresent` — `@Transient @JsonIgnore` флаги для частичных обновлений (отличить «поле не передано» от `null`).

**`ContentBlock`**: `type` (строка: `text`, `image`, `table`, …; текущий редактор пишет блок `richText` с `data.doc` — документом Tiptap), `content` (для текста), `fileId`, `url`, `data` (`Object` — для таблиц и структур; для richText — `{ doc: { type: "doc", content: [...] } }`). Строгой серверной валидации содержимого блоков нет — проверяются только Jakarta-ограничения полей `Card`.

**`deck_categories`**: `id` (UUID-строка), `deckId`, `title`, `position`.

Текущий формат стороны: один блок `richText` с Tiptap-документом, где вопрос и ответ разделены узлом `horizontalRule`/`answerDivider` (или старый формат с отдельными сторонами `text/list/table`). При публикации `QuizQuestion` разбирает документ: до разделителя — публичный вопрос, после — ответ; для JEOPARDY ответ обязателен, варианты не сохраняются (устный вопрос), а при отсутствии текста ответа в старом формате он собирается из правильных `quizOptions`.

### 3.3 Доступ, блокировки и запись

- `AccessService.getDeckForRead`: публичную коллекцию (`isPublic=true`) читает любой аутентифицированный; приватную — только владелец. `getDeckForWrite` — только владелец. Нарушение → `403`/`404`.
- Все изменения содержимого коллекции (создание/обновление/удаление карточек, категорий, смена типа, удаление коллекции) выполняются в транзакции Spring с `DeckContentLock.lock(deckId)` — PostgreSQL-advisory-локом (`pg_advisory_xact_lock(hashtextextended(?, 674321))`), сериализующим редактирование и публикацию между экземплярами backend. В `deleteOwnedContent` блокировки берутся по отсортированному списку `deckId`.
- `DeckService.recordCardEdit` обновляет `updatedAt` через `Update.max("updatedAt", now)` (не перезаписывает более новую дату параллельной правки) и инвалидирует кэш `recent-decks`. Ошибка обновления даты логируется и не откатывает сохранение карточки.
- Удаление коллекции (`DeckService.delete`): `cardRepository.deleteByDeckId`, `categories.deleteByDeckId`, `deckRepository.deleteById` — ручной каскад в приложении (MongoDB не поддерживает внешние ключи), внутри транзакции с advisory-локом и инвалидацией кэша.
- Смена типа коллекции (`updateGameMode`) не переписывает и не удаляет существующие карточки.

### 3.4 Как публикация копирует контент в PostgreSQL

Публикация (`GameService.publish*`) читает коллекции MongoDB под тем же advisory-локом (`DeckContentLock`-совместимый ключ `hashtextextended(deckId, 674321)`):

- QUIZ: каждая карточка → `event_version_questions` (документы `question`/`answer` в `jsonb`, `image_id`, `source_deck_id`, `answer_rule`) и строки `event_version_options` (текст, признак правильного). Требуется минимум два различных непустых варианта и хотя бы один правильный; карточки с вложенными медиа-блоками отклоняются.
- JEOPARDY: категории и карточки → `event_version_jeopardy_categories` и `event_version_jeopardy_questions` (стоимость), вопросы → `event_version_questions` без вариантов (ответ текстом), даже если у карточки были `quizOptions`.
- Изображения **не копируются**: сохраняются `image_id` и `source_deck_id`; при показе в игре backend читает файл из Garage по ключу `decks/<source_deck_id>/<image_id>.webp` после проверки фазы раунда и роли.
- Дальнейшее редактирование или удаление карточек в MongoDB не меняет опубликованный снимок и идущую игру. Однако сам файл в Garage при удалении коллекции не удаляется, поэтому ссылка из снимка на изображение может оставаться рабочей (и наоборот, ручная очистка Garage сломает изображение в опубликованной версии — см. ограничения).

### 3.5 Ограничения консистентности между БД

- Единственная операция, затрагивающая MongoDB и PostgreSQL вместе, — **удаление аккаунта**: `UserService.deleteAccount` (`@Transactional` JPA) сначала вызывает `DeckService.deleteOwnedContent` (удаляет `cards`, `deck_categories`, `decks` в MongoDB и сбрасывает Redis-кэш), затем `userRepository.delete(user)` в PostgreSQL. Общей транзакции нет: сбой между шагами или откат PostgreSQL после успешного удаления в MongoDB оставит «сиротские» документы или удалит контент без удаления пользователя. Компенсаций/outbox нет.
- Ссылки `ownerId`, `deckId`, `source_deck_id`, `image_id` — логические; FK-целостность между хранилищами не поддерживается.
- Многодокументные операции MongoDB (например, удаление карточек по коллекции + категорий + коллекции) не обёрнуты в транзакцию MongoDB (replica set не настроен); частичный сбой может оставить часть документов.
- MongoDB не является источником правды для игр: игровые раунды, ответы, ставки, результаты и баллы читаются только из PostgreSQL.

---

## 4. Redis

### 4.1 Назначение и конфигурация

Redis используется только как кэш; **источником правды он не является**. Клиент — Redisson (`backend/src/main/java/com/cards/bootstrap/RedisConfig.java`): `Config.setLazyInitialization(true)`, `useSingleServer()` с адресом `redis://${app.redis.host}:${app.redis.port}`, `connectTimeout=300ms`, `timeout=300ms`, `retryAttempts=0`, `connectionMinimumIdleSize=1`. Хост/порт: `REDIS_HOST`/`REDIS_PORT` (по умолчанию `localhost:6379`), в Compose для backend — `APP_REDIS_HOST=redis-db`, `APP_REDIS_PORT=6379`.

`redis.conf` (монтируется в контейнер `redis:8.10.1-alpine`, команда `redis-server /usr/local/etc/redis/redis.conf`):

| Параметр | Значение | Смысл |
|---|---|---|
| `appendonly` | `yes` | AOF включён; каталог `/data` (том `./redis_data`) |
| `protected-mode` | `no` | Защита зависит от сетевой изоляции/порта `127.0.0.1:6379` |
| `maxmemory` | `256mb` | Ограничение памяти |
| `maxmemory-policy` | `allkeys-lru` | При заполнении вытесняется любой ключ по LRU — допустимо только потому, что все ключи восстанавливаемы |

Compose задаёт healthcheck `redis-cli ping` для контейнера, но `spring-app` в `depends_on` не ждёт Redis (ждёт только PostgreSQL и MongoDB); при недоступности Redis backend продолжает работать за счёт обработки ошибок в кэшах.

### 4.2 Ключи, формат и TTL

| Ключ | Код | Значение | TTL | Инвалидация |
|---|---|---|---|---|
| `cards:recent-decks:v1:<ownerId>` | `backend/src/main/java/com/cards/modules/content/deck/RecentDecksCache.java` | JSON `Snapshot { decks: List<Deck>, total: number }` — первая страница списка коллекций владельца (`PageRequest.of(0, 10, Sort.by(desc("updatedAt"), asc("id")))`), либо маркер загрузки `loading:<uuid>` | 10 минут (`Duration.ofMinutes(10)`) на итоговом снимке; маркер — 2 секунды (`LOAD_TIMEOUT`) | `invalidate(ownerId)` удаляет ключ при создании/изменении/удалении коллекции и карточек, смене типа/категорий, удалении контента аккаунта |
| `cards:published-question:v1:<questionId>` | `backend/src/main/java/com/cards/modules/games/cache/PublishedQuestionCache.java` | JSON `Question { blocks, options: List<Option>, answerRule }` — только неизменяемое содержимое опубликованного вопроса (без правильного ответа и состояния игроков) | 10 минут (`Duration.ofMinutes(10)`) | Не инвалидируется: опубликованные вопросы неизменяемы, ключ живёт до истечения TTL |

### 4.3 Как работает кэш

**`RecentDecksCache.getOrLoad(ownerId, load)`** (только при точном совпадении `Pageable` с `PAGE`, иначе `DeckService.listMine` читает MongoDB напрямую):
1. Читает `RBucket<String>` с `StringCodec`.
2. Если значение есть и не начинается с `loading:` — десериализует `Snapshot` и возвращает `PageImpl` (без обращения к MongoDB).
3. Если значения нет — пытается поставить **single-flight маркер** `loading:<uuid>` через `setIfAbsent(marker, 2s)`. Только владелец маркера (`mayPublish = true`) будет писать снимок; остальные параллельные запросы просто загружают данные из MongoDB и возвращают их, не перезаписывая кэш.
4. Всегда вызывает `load.get()` (MongoDB). Если `mayPublish`, сериализует снимок и делает **CAS** `compareAndSet(expected(marker) → value, TTL 10m)`: если за время загрузки ключ был инвалидирован (удалён) или заменён другим маркером, CAS не пройдёт и устаревший результат не вернётся в кэш. Тест `RecentDecksCacheTest` проверяет сценарий «инвалидация во время загрузки не публикует старую страницу», попадание в кэш и работу при недоступном Redis.

**`PublishedQuestionCache.get(id, load)`**:
1. Читает ключ; при попадании возвращает десериализованный `Question`.
2. При промахе или ошибке Redis/JSON вызывает `load.get()` (запросы к PostgreSQL: `event_version_questions.question`, `event_version_options`, `answer_rule`).
3. Пытается записать значение с TTL 10 минут; ошибки записи подавляются.

### 4.4 Деградация и восстановление

- Все обращения к Redis в обоих кэшах обёрнуты в `try/catch (RedisException | JacksonException)`: при недоступности Redis, таймауте или битом JSON чтение/запись кэша игнорируются, запрос обслуживается из основного хранилища (MongoDB для списка коллекций, PostgreSQL для опубликованного вопроса). Ошибка Redis не приводит к ошибке API или остановке игры.
- **Правило восстановления:** Redis — расходуемый кэш. После перезапуска, очистки или вытеснения по LRU ключи пересоздаются из источника правды: `cards:recent-decks:*` — из MongoDB, `cards:published-question:*` — из PostgreSQL. Никакие подтверждённые действия, ставки, ответы, дедлайны, права и балансы в Redis не хранятся.
- Снимок активной комнаты `cards:session:v1:*`, кэш настроек версии, сводки рынка/рейтинга, presence, rate limiting в Redis и очередь дедлайнов на ZSET **не реализованы**; в коде и Compose их нет. Возможные направления развития — в [карте рисков](./10-risks-and-roadmap.md).

---

## 5. Garage (S3-хранилище медиа)

### 5.1 Конфигурация single-node

`garage.toml`:

| Параметр | Значение |
|---|---|
| `metadata_dir` | `/var/lib/garage/meta` (том `garage_meta`) |
| `data_dir` | `/var/lib/garage/data` (том `garage_data`) |
| `db_engine` | `sqlite` |
| `replication_factor` | `1` |
| `rpc_bind_addr` | `[::]:3901` |
| `[s3_api] s3_region` | `garage` |
| `[s3_api] api_bind_addr` | `[::]:3900` |

Compose (`docker-compose.yml`): сервис `garage`, образ `dxflrs/garage:v2.6.0`, команда `["/garage", "server", "--single-node"]`, переменная `GARAGE_RPC_SECRET` из `credentials.env`, порт `127.0.0.1:${GARAGE_PORT:-3900}:3900`, монтирование `./garage.toml:/etc/garage.toml:ro`.

Создание бакета и ключа выполняется вручную командами `garage` (см. `docs/DOCKER.md`):
- бакет **`cards-images`**;
- ключ **`cards-backend`** с правами `--read --write` на бакет;
- значения ключа записываются в `GARAGE_ACCESS_KEY` и `GARAGE_SECRET_KEY` в `credentials.env` (в коде/документации значения не хранятся).
- Backend: `app.storage.endpoint=${GARAGE_ENDPOINT:http://localhost:3900}`, `app.storage.bucket=${GARAGE_BUCKET:cards-images}`, `app.storage.access-key`, `app.storage.secret-key`; в Compose — `GARAGE_ENDPOINT=http://garage:3900`.

Оба хранилища (`ImageStorage`, `MarketVideoStorage`) используют AWS SDK S3: `endpointOverride`, регион `garage`, статические credentials, `pathStyleAccessEnabled(true)`, `chunkedEncodingEnabled(false)`, проверки контрольных сумм `WHEN_REQUIRED`. Если ключи пустые — `IllegalStateException("Garage credentials are not configured")`.

### 5.2 Ключи объектов и приватность

| Тип | Scope | Ключ объекта | Кто создаёт | Кто читает |
|---|---|---|---|---|
| Изображение коллекции | `decks/<deckId>` (deckId — 24 hex, проверяется `ImageController.deckScope`) | `decks/<deckId>/<imageId>.webp` | Владелец коллекции (`POST /api/decks/{deckId}/images`), запись проверяется `AccessService.getDeckForWrite` | Чтение `GET /api/decks/{deckId}/images/{imageId}` — `getDeckForRead`; в игре — `GET /api/sessions/{id}/game/images/{imageId}` (ведущий) и `/api/lobby/{id}/game/images/{imageId}` (игрок с токеном) |
| Изображение мероприятия (рынок, лот аукциона) | `events/<eventId>` | `events/<eventId>/<imageId>.webp` | Владелец мероприятия (`POST /api/events/{eventId}/images`, `games.get(eventId, userId)`) | `GET /api/events/{eventId}/images/{imageId}` — владелец; в игре — те же игровые эндпоинты изображений с проверкой фазы/роли (`PlayService.currentImage`) |
| Видео раскрытия рынка | `events/<eventId>` | `events/<eventId>/videos/<videoId>.mp4` | Владелец мероприятия (`POST /api/events/{eventId}/market-videos`, multipart `file`) | Только ведущий через `GET /api/sessions/{id}/game/market/videos/{videoId}` при текущем раунде MARKET в `AWAIT_RESULT`, после `startMarketVideo` и только для совпадающего `videoId`; поток отдаётся общим экраном |

- Бакет и объекты **приватные**: публичных URL, presigned-ссылок и прямого доступа из браузера к Garage нет. Все ответы с медиа выставляют `Cache-Control: no-store` и `X-Content-Type-Options: nosniff`.
- Область видимости изображений в игре ограничена `PlayService.currentImage`: для раунда `JEOPARDY` в фазе `BOARD` и для любой `PREPARING` — `null`; для `AUCTION` — изображение текущего лота (доступно в любой фазе лота); для вопроса викторины/«Своей игры» — только в `RESULT` и только если заданы `image_id` и `source_deck_id` (scope `decks/<source_deck_id>`); для MARKET — изображение события из `event_version_market_settings` (scope `events/<eventId>`). Запрос любого другого `imageId` возвращает `404`.

### 5.3 Изображения: валидация, конвертация, лимиты

`ImageStorage`:
- лимит размера — до **10 МиБ** (`10 * 1024 * 1024`), проверяется и по `MultipartFile.getSize()`, и по длине массива;
- одновременная обработка — не более **2** (`Semaphore(2)`, `tryAcquire()` без ожидания; при занятости `429` «Загрузка изображений занята…»);
- формат: только **JPEG и PNG** (проверка через `ImageIO`/`ImageReader.getFormatName()`); SVG/GIF/прочее отклоняются; максимальное разрешение — **20 000 000 пикселей**;
- изображение декодируется в `BufferedImage` (снимает метаданные/скрытые полезные нагрузки), сохраняется во временный PNG, затем вызывается внешний процесс **`cwebp -quiet -q 82 png -o webp`** (таймаут 30 секунд, при таймауте процесс принудительно завершается); временные файлы удаляются в `finally`;
- готовый WebP загружается в бакет с `Content-Type: image/webp` под ключом `<scope>/<uuid>.webp`; возвращается сгенерированный UUID;
- чтение — `getObjectAsBytes`; при S3-ошибке 404 — `NotFoundException` (HTTP 404);
- в Docker-образе backend установлены `libwebp-tools` (`cwebp`) и `ffmpeg` (включая `ffprobe`): `Dockerfile` выполняет `apk add --no-cache libwebp-tools ffmpeg`.

### 5.4 Видео: валидация и поток

`MarketVideoStorage`:
- лимит — **50 МиБ** (`50 * 1024 * 1024`); `spring.servlet.multipart.max-file-size=50MB`, `max-request-size=51MB`; максимум **2** одновременные загрузки (`Semaphore(2)`, иначе `429`);
- файл сохраняется во временный `.mp4`; проверяется наличие сигнатуры MP4 (`ftyp` в байтах 4–7);
- внешний **`ffprobe`** (`-v error -protocol_whitelist file,pipe -select_streams v:0 -show_entries stream=codec_name:format=duration -of default=noprint_wrappers=1`, таймаут 15 секунд) проверяет кодек **H.264** и длительность **от 1 до 300 секунд**; длительность сохраняется как `ceil(seconds * 1000)` в `market_video_assets.duration_ms`;
- объект загружается под ключ `events/<eventId>/videos/<uuid>.mp4` с `Content-Type: video/mp4`, затем вставляется строка `market_video_assets`; временный файл удаляется в `finally`;
- `video_id` привязывается к этапу MARKET только после проверки в `GameService.save`, что `market_video_assets` принадлежит этому мероприятию; публикация дополнительно требует `preset_outcome` для видео (`videoId != null && presetOutcome == null` → ошибка валидации);
- воспроизведение: `MarketVideoController.stream` проверяет владельца сессии (`PlayService.marketVideo`), статус `RUNNING`, текущий раунд MARKET в фазе `AWAIT_RESULT`, совпадение `video_id` и отсутствие более нового раунда; отдаёт `InputStreamResource` с `Content-Length` и `Content-Type: video/mp4` (без `Accept-Ranges`; общий экран скачивает файл как `Blob` через `fetch` и проигрывает через `URL.createObjectURL`).

### 5.5 Что Garage не делает и что не удаляется автоматически

- В backend-коде **нет ни одного вызова удаления объектов** из Garage (`DeleteObject`/`DeleteBucket` отсутствуют в `backend/src/main/java`; тестовый `GarageIntegrationTest` чистит объект только в тесте). Замена изображения карточки, удаление карточки/коллекции/мероприятия, удаление аккаунта, смена видео — все оставляют прежние объекты в бакете навсегда. Сборки мусора (GC) нет.
- `market_video_assets` удаляется каскадом при удалении мероприятия, а файл в Garage остаётся.
- При удалении коллекции MongoDB изображения карточек остаются доступны по прямому ключу `decks/<deckId>/...` (если знать UUID) через игровой эндпоинт при наличии подходящего опубликованного вопроса с `source_deck_id`; отдельного удаления нет.
- При отсутствии бакета/ключей или недоступности Garage загрузка/чтение вернут ошибку (5xx), кэширования или резервного локального хранилища нет.

---

## 6. Сохранение согласованности

### 6.1 Транзакции и блокировки PostgreSQL

- **Транзакции**: `@Transactional` на сервисных методах (`GameService`, `LobbyService`, `PlayService` и др.) и программные `TransactionTemplate` в `PlayService` с тем же менеджером транзакций JPA/Hibernate; `JdbcTemplate` и Hibernate участвуют в одной транзакции при общем `DataSource`.
- **Блокировка сессии**: все изменяющие команды живой игры захватывают строку `game_sessions` через `SELECT … FROM game_sessions WHERE id=? FOR UPDATE` (`PlayRepository.lock`, `hostLock`, `lockRunning`, `JeopardyBuzzer.press`, `LobbyService.leave/kick/close`, `PlayService`). Это сериализует старт, ответы, ставки, оценки, переходы раундов, ручные корректировки и обработку дедлайнов внутри комнаты и между экземплярами backend.
- **Чтение состояния**: `PlayService.inRead` использует `TransactionTemplate` с `readOnly=true` и `ISOLATION_REPEATABLE_READ` — снимок согласован между несколькими SELECT; чтения не ждут блокировку сессии, если не требуется расчёт наступившего срока. Если `repository.needsSettlement(id)` истинно (наступил `opened_at`/`deadline`, все ответили в QUIZ, все проголосовали в JEOPARDY VOTE/ALL), чтение сначала отдельно вызывает `settleLocked` (write-транзакция с блокировкой строки), затем читает снимок.
- **Ленивое завершение и планировщик**: `PlayDeadlineScheduler.processDueRounds()` каждую секунду (`fixedDelay = 1000`) выбирает до 200 сессий с наступившими сроками (`PREPARING.opened_at <= now`, `OPEN.deadline <= now`, `RESULT` QUIZ с включённым `auto_advance_seconds` и `result_at + delay <= now`), сортирует по сроку, обрабатывает максимум 50 за тик; для каждой вызывает `PlayService.settleTimed` с `SET LOCAL lock_timeout = '250ms'`, чтобы занятая комната не блокировала остальные; ошибка откладывает сессию на 30 секунд (`retryAfter`, `ConcurrentHashMap` в памяти процесса). Смещение `offset` обеспечивает обход при большом числе просроченных.
- **Блокировка лобби и мероприятий**: `LobbyService.open` блокирует строку пользователя (`users FOR UPDATE`), затем строку мероприятия (`events FOR UPDATE`), сериализуя открытие комнат и публикацию; `join/joinAccount` блокируют строку комнаты по коду/`invite_id`; `kick/close/leave` — строку сессии.
- **Advisory-локи контента**: `DeckContentLock` и `GameService.publish` используют `pg_advisory_xact_lock(hashtextextended(deckId, 674321))`; при публикации нескольких коллекций локи берутся в отсортированном порядке `TreeSet<String>` во избежание дедлоков.
- **Оптимистическая блокировка черновика**: `events.revision` + `FOR UPDATE` в `lockDraft`; при несовпадении `expectedRevision` → `409`.
- **Идемпотентность ответов/ставок**: upsert/`ON CONFLICT` в сочетании с блокировкой строки сессии и естественными ключами (см. 6.3).
- **Ограничение времени в планировщике**: `lock_timeout = 250ms` только локально на транзакцию; при таймауте блокировки исключение приводит к отложенной повторной попытке.

### 6.2 Ledger и воспроизводимость расчётов

- Баланс — исключительно сумма `game_score_entries.amount` по `(session_id, player_id)`; UPDATE/DELETE записей журнала в коде нет.
- Начальный баланс — запись `INITIAL` при старте игры (уникальна на игрока/сессию).
- Начисления раундов пишутся отдельными видами (`QUIZ`, `MARKET`, `JEOPARDY`, `AUCTION`, `ROULETTE`, `CASE`) и защищены частичными уникальными индексами (кроме CASE/AUCTION, где защита — ключи/фаза раунда и блокировка).
- Ручная корректировка — отдельная запись `MANUAL` + строка аудита `game_manual_adjustments` с причиной и автором; баланс не переписывается.
- Модификаторы динамического баланса используют **сохранённый снимок рангов** `game_round_rank_snapshot`, а не пересчёт по текущим балансам; бросок лидера сохраняется в `game_leader_draws` один раз на раунд.
- Все денежные/балльные расчёты — целочисленные (`long`, `BigInteger`/`Math.*Exact`, `BigDecimal` с `FLOOR` для рулетки), без двоичной плавающей арифметики; детерминированное распределение остатков рынка описано в `04-live-games.md`.

### 6.3 Карта идемпотентности

| Операция | Ключ/механизм | Поведение при повторе |
|---|---|---|
| Создание черновика (`revision=0`) | `events.id` + сравнение содержимого | Тот же результат при идентичных данных, иначе `409` |
| Сохранение черновика (`revision>0`) | `expectedRevision` + `FOR UPDATE` | `409` при устаревшей ревизии |
| Публикация | `(event_id, published_version_id, published_revision)` + `publishedRevision == revision` | Возврат без новой версии (кроме `publishFresh`) |
| Открытие лобби | пользователь + мероприятие `FOR UPDATE`; активная сессия того же мероприятия | Возвращает существующее лобби; при другом активном лобби — `409` или замена по `replaceExisting=true` |
| Вход игрока | `X-Join-Request-Id` + детерминированный HMAC-токен; UNIQUE `(session_id, join_request_id)` | Возвращает того же игрока и токен; при других данных — `409`; после kick/leave — `410` |
| Старт игры | `game_sessions.status`; `INITIAL ON CONFLICT DO NOTHING` | Повторный вызов при `RUNNING`/`FINISHED` возвращает текущий View |
| Ответ QUIZ | PK `game_quiz_answers (round_id, player_id)` + сравнение выбора | Тот же выбор — возврат View; другой — `409` «Ответ уже принят» |
| Ставка MARKET | PK `(round_id, player_id, outcome)` + `expectedRevision` + равенство суммы | Та же сумма — возврат View; устаревшая ревизия — `409` |
| Голос JEOPARDY | PK `(round_id, player_id)` + `ON CONFLICT DO NOTHING` | Повтор того же вопроса — успех; другого — `409` «Ваш голос уже принят» |
| «Готов» JEOPARDY | PK `(round_id, player_id)` | Повтор возвращает прежнюю квитанцию `{position, receivedAt}`, даже если раунд уже закрыт |
| Оценка/ответ JEOPARDY | PK `game_jeopardy_answers`, уникальный индекс `JEOPARDY` в ledger, проверка `round.result` и `respondentId` | Повтор с той же оценкой после `RESULT` возвращает View; иная оценка — `409` |
| Ставка AUCTION | `game_auction_bids.id = commandId` | Тот же `commandId` с теми же параметрами — возврат состояния; иные параметры/чужой id — `409` |
| Ставка ROULETTE | `game_roulette_bets.id = commandId` | Тот же `commandId` с теми же параметрами — возврат состояния; иной — `409` |
| Закрытие/исход MARKET, preset, видео | Проверка `phase=RESULT` + равенство исхода; `game_market_reveals ON CONFLICT DO NOTHING`; уникальный индекс `MARKET` в ledger | Повторный вызов после `RESULT` возвращает View без повторного расчёта; другой исход — `409` «Результат уже зафиксирован» |
| Запуск кейса (HOST) | Проверка `phase=AWAIT_RESULT`; PK `game_case_results`; вставка ledger только при `inserted=1` | Повтор после `RESULT` возвращает состояние |
| Закрытие аукциона | Проверка `phase=RESULT` + `game_auction_rounds` | Повтор возвращает состояние, повторного списания нет |
| Ручная корректировка | `game_manual_adjustments.id = commandId` + сравнение всех полей | Тот же запрос — возврат View; иные данные — `409` |
| Следующий раунд | `expected roundId` | Повтор с прежним `roundId` после перехода возвращает текущий View без нового перехода (`next` проверяет `round.id == expected`) |

### 6.4 Известные ограничения согласованности

1. **Dual-write PostgreSQL/MongoDB** возможен только в `deleteAccount` (см. 3.5): нет общей транзакции, outbox или компенсирующих операций; возможны «осиротевшие» документы и частичное удаление. Остальные операции работают строго с одним из хранилищ (публикация только читает MongoDB и пишет в PostgreSQL).
2. **Garage без очистки**: удаление/замена медиа не удаляет объекты; аккаунт, коллекция, мероприятие или видео в Garage не вычищаются. Политика хранения и GC не реализованы.
3. **Redis — единственный экземпляр** с `allkeys-lru` и AOF; при перезапуске/потере кэш восстанавливается из PostgreSQL/MongoDB, но в промежутке возможны лишние чтения. Кэш не является блокировкой и не гарантирует актуальность дольше TTL.
4. **`game_commands` отсутствует** в текущей схеме, хотя упоминается в исторических документах/ER2 как целевая модель. Фактическая идемпотентность обеспечивается таблицами natural-key/`commandId` и блокировкой сессии (см. 6.3); единого журнала команд нет.
5. **Завершение игры не создаёт отдельного снимка финала**: итог — статус `FINISHED` и агрегация ledger; время завершения и «замороженный» рейтинг отдельной таблицей не хранятся.
6. **Удаление аккаунта**: `refresh_tokens` удаляются каскадом, но выданные access-JWT становятся недействительны только при обращении к API (пользователь не находится в `users` → `NotFoundException`), без централизованного списка отзыва; `session_players.user_id` обнуляется, но имя/токен игрока в чужих сессиях остаются (см. HANDBOOK, §8).
7. **Аватар игрока** (`AvatarRegistry`) хранится только в памяти процесса (`ConcurrentHashMap<UUID, String>`), не в БД; после перезапуска backend аватары теряются, клиент показывает запасной. Это осознанное временное решение в коде.
8. **Документационные расхождения**: `PLAN_DB.md` и архивные ссылки на удалённый `docs/live-games-plan.md` описывают исторические миграции V2–V5/V32 и `db/legacy-migration`; в репозитории только `V1__baseline.sql`. `docs/ER/current-implementation.md` — исторический снимок на 30 ноября 2026 года, его следует сверять с кодом и этой главой.

---

## Связанные разделы

- [01. Продукт и контекст](./01-product-and-context.md)
- [02. Backend](./02-backend.md)
- [04. Живые игры](./04-live-games.md)
- [05. Frontend](./05-frontend.md)
- [06. API и безопасность](./06-api-and-security.md)
- [07. Деплой и эксплуатация](./07-deployment-and-ops.md)
- [08. Тестирование](./08-testing.md)
- [09. Архитектурные решения](./09-decisions.md)
- [10. Риски и развитие](./10-risks-and-roadmap.md)
- [README раздела](./README.md)
