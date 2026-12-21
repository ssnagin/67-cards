# 02. Backend

## 2.1. Общая организация

Backend — единый Spring Boot 4.1.1-модуль на Java 25 (`backend/build.gradle.kts`, точка входа `backend/src/main/java/com/cards/App.java` с `@EnableScheduling`). Приложение построено как **модульный монолит**: предметные области разделены пакетами `com.cards.modules.*`, общие контракты и обработка ошибок вынесены в `com.cards.commons.*`, конфигурация Spring — в `com.cards.bootstrap.*`. Сборка — Gradle Kotlin DSL, итоговый артефакт — `app.jar`, внутри образа также устанавливаются `cwebp` и `ffmpeg`/`ffprobe`.

```mermaid
flowchart TB
    subgraph bootstrap["com.cards.bootstrap"]
        SC["SecurityConfig"]
        JC["JwtConfig / AuthenticationConfig / PasswordConfig"]
        RC["RedisConfig / RepositoryConfig"]
    end
    subgraph commons["com.cards.commons"]
        CUID["security.CurrentUserId"]
        GEH["web.GlobalExceptionHandler / NotFoundException"]
    end
    subgraph accounts["modules.accounts"]
        AAuth["auth: /api/auth, JWT, refresh"]
        AProf["profile: /api/users, CurrentUserService"]
        APers["persistence: Users, UserRepository (JPA)"]
    end
    subgraph content["modules.content"]
        CDeck["deck: /api/decks, категории"]
        CCard["card: /api/decks/{id}/cards"]
        CAccess["access.AccessService"]
    end
    subgraph games["modules.games"]
        GApi["api: /api/events, /api/sessions, /api/lobby"]
        GEng["engine: GameService, LobbyService, PlayService, PlayViewReader"]
        GModes["engine.modes: Quiz, Jeopardy, Market, Auction, Roulette, Case"]
        GRules["rules: EconomyRules, AuctionRules, CaseRules"]
        GPers["persistence / model / cache / scheduling"]
    end
    subgraph media["modules.media"]
        MImg["ImageController / ImageStorage"]
        MVid["MarketVideoStorage"]
    end
    subgraph demo["modules.demo"]
        Demo["DemoData / DemoInstallation"]
    end
    accounts --> commons
    content --> commons
    games --> commons
    games --> content
    media --> content
    media --> games
    accounts --> content
    demo --> accounts
    demo --> content
    demo --> games
    bootstrap --> accounts
    bootstrap --> content
    bootstrap --> demo
```

Модульные зависимости, которые стоит знать:

- `accounts` использует `content.DeckService.deleteOwnedContent` при удалении аккаунта (историческая связь модулей, описана в `docs/HANDBOOK.md`).
- `games` читает коллекции и карточки через `content` (`AccessService`, `CardService`), `media` использует проверки доступа `content` и `games` при загрузке/выдаче медиа.
- `demo` — опциональный загрузчик (`ApplicationRunner`), вызывает публичные операции `accounts`, `content`, `games`, `media`.

## 2.2. Модули и ключевые классы

| Модуль | Назначение | Основные пакеты и классы | HTTP-точки |
|---|---|---|---|
| `accounts` | Регистрация, вход, JWT и refresh-токены, профиль, определение текущего пользователя | `auth`: `AuthController`, `AuthService`, `JwtService`, `RefreshTokenService`, `BcryptSha256PasswordEncoder`, `CustomUserDetailsService`, `LoginRequest`, `RegisterRequest`, `LoginResponse`, `StatusResponse`; `profile`: `ProfileController`, `UserController`, `UserService`, `CurrentUserService`, `UpdateProfileRequest`, `UserResponse`; `persistence`: JPA-сущность `Users`, `Role`, `UserRepository` | `/api/auth/register`, `/login`, `/refresh`, `/logout`; `GET/PATCH/DELETE /api/users/me` |
| `content` | Библиотека коллекций и карточек, категории, права чтения/записи | `deck`: `DeckController`, `DeckService`, `DeckCategoryController`, `DeckRepository`, `DeckCategoryRepository`, `DeckContentLock`, `RecentDecksCache`, модель `Deck`, `DeckType`; `card`: `CardController`, `CardService`, `CardRepository`, модель `Card`, `CardSide`, `ContentBlock`; `access`: `AccessService` | `/api/decks`, `/api/decks/{deckId}/cards`, `/api/decks/{deckId}/categories`, `/api/decks/{deckId}/images` |
| `games` | Конструктор мероприятий, публикация, лобби, живая сессия, шесть игровых механик, планировщик | `api`: `GameController`, `LobbyController`, `PlayController`, `GameImageController`, `MarketVideoController`; `engine`: `GameService`, `LobbyService`, `LobbyJoinLimiter`, `PlayService`, `PlayViewReader`, `JeopardyViewReader`, `JeopardyBuzzer`, `DynamicBalance`, `AvatarRegistry`, `LobbyException`, `QuizQuestion`, `modes.*`; `model`: `GameModels`, `LobbyModels`, `model.play.*`; `persistence`: `PlayRepository`, `RankingSnapshotRepository`, `RankSnapshot`, `RankingPlayer`, `PublishedStage`; `rules`: `EconomyRules`, `AuctionRules`, `CaseRules`; `cache`: `PublishedQuestionCache`; `scheduling`: `PlayDeadlineScheduler` | `/api/events/**`, `/api/sessions/**`, `/api/lobby/**` |
| `media` | Загрузка, валидация и выдача изображений и видео через Garage | `ImageController`, `ImageStorage`, `MarketVideoStorage` | `/api/decks/{id}/images`, `/api/events/{id}/images`, `/api/events/{id}/market-videos`, `/api/sessions/{id}/game/images/...`, `/api/sessions/{id}/game/market/videos/...` |
| `demo` | При `DEMO_ENABLED=true` создаёт демо-аккаунт `demo@example.invalid`, коллекцию и опубликованное мероприятие со всеми шестью механиками; идемпотентно продолжает по `DemoInstallation` и не перезаписывает завершённую установку | `DemoData` (`ApplicationRunner`), `DemoInstallation` (JPA), `DemoInstallationRepository` | — |
| `commons` | Общий контракт текущего пользователя и единый формат ошибок | `security.CurrentUserId` (интерфейс), `web.GlobalExceptionHandler`, `web.NotFoundException` | — |
| `bootstrap` | Безопасность, JWT, пароли, Redisson, разделение JPA/Mongo-репозиториев | `SecurityConfig`, `JwtConfig`, `AuthenticationConfig`, `PasswordConfig`, `RedisConfig`, `RepositoryConfig` | — |

### `bootstrap` подробнее

- `SecurityConfig` задаёт stateless `SecurityFilterChain`: CORS из `app.cors.allowed-origins`, отключённый CSRF, отключённые form-login/httpBasic, `oauth2ResourceServer().jwt(...)`. Публичные маршруты: `/api/auth/**`, вход/выход/просмотр лобби и игровые команды игрока по `/api/lobby/**` (список `requestMatchers` в коде), остальное требует аутентификации. JWT-конвертер читает claim `role` без префикса.
- `JwtConfig` создаёт HS256-ключ из Base64-секрета `app.jwt.secret` (минимум 32 байта после декодирования, иначе приложение не стартует), `NimbusJwtEncoder` и `NimbusJwtDecoder`.
- `PasswordConfig` возвращает `BcryptSha256PasswordEncoder`.
- `AuthenticationConfig` предоставляет `AuthenticationManager` из конфигурации Spring Security.
- `RedisConfig` создаёт `RedissonClient` с ленивой инициализацией, одиночным сервером `app.redis.host:port`, таймаутами 300 мс и без повторов.
- `RepositoryConfig` явно разводит сканирование: JPA-репозитории (`UserRepository`, `DemoInstallationRepository`) и Mongo-репозитории (`DeckRepository`, `CardRepository`).

## 2.3. Слои внутри модулей

| Слой | Примеры | Правила |
|---|---|---|
| `api` | `PlayController`, `LobbyController`, `GameController`, `DeckController`, `CardController`, `ProfileController` | Маршрут, `@Valid` на DTO, вызов сервиса, HTTP-статус и `Cache-Control: no-store` для игровых ответов. Вся бизнес-логика — ниже |
| DTO / модели | `record`-типы: `PlayController.Next`, `AnswerChoice`, `Bet`, `AuctionBid`, `RouletteBetRequest`, `AutoAdvanceRequest`, `GameModels.SaveRequest`, `Stage`, `QuizSettings`, `LobbyModels.JoinRequest` | Jakarta Validation (`@NotNull`, `@Min`, `@Max`, `@Size`, `@Pattern`, `@AssertTrue`), компактные конструкторы для значений по умолчанию. Исключения из правил: `Deck` и `Card` (Mongo-документы) отдаются наружу как есть; `UserController` отдаёт `UserResponse` |
| `service` / `engine` | `AuthService`, `UserService`, `DeckService`, `CardService`, `GameService`, `LobbyService`, `PlayService` | Правила, проверки, транзакции. `PlayService` дополнительно играет роль фасада и оркестратора транзакций для `modes.*` |
| `persistence` | `UserRepository` (JPA), `DeckRepository` / `CardRepository` (Mongo), `PlayRepository`, `RankingSnapshotRepository` | Доступ к данным; `PlayRepository` — не Spring-бин, а класс с `JdbcTemplate` и `EntityManager`, создаваемый в `PlayService` внутри транзакции вызывающего кода |
| `rules` | `EconomyRules`, `AuctionRules`, `CaseRules` | Чистые функции без зависимостей от БД; проверяются отдельными unit-тестами |
| `cache` | `PublishedQuestionCache`, `RecentDecksCache` | Кэш в Redis через Redisson; ошибки Redis/JSON подавляются с откатом на источник истины |
| `scheduling` | `PlayDeadlineScheduler`, `@Scheduled` очистка `refresh_tokens` в `RefreshTokenService` | Фоновая обработка сроков; повторная проверка условий под блокировкой |
| `model.play` | `View`, `AuctionState`, `RouletteState`, `CaseState`, `JeopardyState`, `BoardCategory`, `MarketStats`, `PlayerScore`, `AutoAdvance` | Неизменяемые `record`-снимки состояния для конкретной роли |

### Пример слоя `api`: `PlayController`

`PlayController` (`backend/src/main/java/com/cards/modules/games/api/PlayController.java`) — показательный контроллер игровых команд:

- внутри контроллера объявлены компактные `record`-DTO запросов с валидацией, например `Bet(@NotNull UUID roundId, @NotNull @Min(0) @Max(1) Integer outcome, @NotNull @Min(0) Long amount, @NotNull @Min(0) Long expectedRevision)`;
- хостовые команды (`/api/sessions/{id}/game/**`) берут владельца через `CurrentUserId`, гостевые (`/api/lobby/{id}/game/**`) — через заголовок `X-Player-Token`;
- все успешные ответы оборачиваются в `ResponseEntity.ok().cacheControl(CacheControl.noStore())`;
- `LobbyException` перехватывается локальным `@ExceptionHandler` и возвращает `{ "message": ... }` со статусом из исключения и `no-store`.

Аналогично устроены `LobbyController` (дополнительно отдаёт `Retry-After: 60` при `429`) и `GameImageController`/`MarketVideoController`.

## 2.4. Гибридный доступ к данным

В проекте сознательно сосуществуют два способа работы с PostgreSQL и отдельный доступ к MongoDB:

| Что | Технология | Где в коде |
|---|---|---|
| Пользователи, демо-установка | Spring Data JPA / Hibernate | `Users`, `UserRepository`, `DemoInstallation`, `DemoInstallationRepository` |
| Чтение типа опубликованного этапа и запись снимка рангов раунда | Hibernate/JPQL поверх тех же таблиц | `PublishedStage` (`@Immutable`), `RankingSnapshotRepository` (`RankingPlayer`, `RankSnapshot`) |
| Коллекции, карточки, категории | Spring Data MongoDB и `MongoOperations` | `content.deck.*`, `content.card.*` |
| Черновики и версии мероприятий, лобби, раунды, ставки, ответы, журнал баллов, refresh-токены | `JdbcTemplate` с параметризованным SQL | `GameService`, `LobbyService`, `PlayService`, `PlayRepository`, `*Mode`, `RefreshTokenService` |

**Почему так.** Игровые потоки опираются на возможности PostgreSQL, которые неудобно или неэффективно выражать через ORM: явные блокировки строк `SELECT ... FOR UPDATE` как единая точка сериализации комнаты, `ON CONFLICT DO NOTHING`/`DO UPDATE`, частичные уникальные индексы, `clock_timestamp()` для серверного времени, `generate_series` для поиска свободного места, `jsonb` для текста вопроса, транзакционные advisory-блокировки, `REPEATABLE READ`-снимки для чтения. Обычные сущностные операции (`users`, профиль, демо) остаются на JPA. Смешение стилей усложняет поддержку; фактическое распределение операций между JPA и JDBC описано в этом разделе и [главе о живых играх](./04-live-games.md).

**Транзакции.** `PlayService` использует один и тот же `PlatformTransactionManager` (JPA/Hibernate) для `@Transactional` и программных `TransactionTemplate`: `readTx` — `readOnly`, `REPEATABLE_READ`; `writeTx` — запись по умолчанию. Благодаря общему `DataSource` запросы `JdbcTemplate` и Hibernate участвуют в одной транзакции; после вставок через `EntityManager` в `RankingSnapshotRepository` вызывается `flush()`, чтобы последующий JDBC-код увидел записи.

**Миграции.** Схемой PostgreSQL управляет Flyway (`backend/src/main/resources/db/migration/V1__baseline.sql`); Hibernate настроен на `spring.jpa.hibernate.ddl-auto=validate`, `spring.jpa.open-in-view=false`. Все изменения схемы схлопнуты в baseline; после применения файл не редактируется, новые изменения оформляются миграциями `V2__*.sql` и далее (`docs/DOCKER.md`). MongoDB-индексы (`@Indexed`) создаются при старте (`spring.data.mongodb.auto-index-creation=true`).

**Кэш.** Redisson-кэши:
- `RecentDecksCache` — ключ `cards:recent-decks:v1:<ownerId>`, первая страница списка коллекций (10 записей, сортировка `updatedAt DESC, id ASC`), TTL 10 минут, защита от «гонки заполнителей» через маркер загрузки и `compareAndSet`, инвалидация при создании/изменении/удалении коллекции, карточки, категории;
- `PublishedQuestionCache` — ключ `cards:published-question:v1:<questionId>`, только неизменяемые опубликованные блоки вопроса, варианты и `answerRule` (без правильных ответов и состояния игроков), TTL 10 минут, при ошибке Redis или JSON — загрузка из PostgreSQL.

Расширенное использование Redis (снимок комнаты, присутствие, rate limiting, очередь дедлайнов) не реализовано; возможные направления отмечены в [карте рисков](./10-risks-and-roadmap.md).

## 2.5. Игровой движок

### 2.5.1. Состав движка

```mermaid
flowchart TB
    Ctl["api: GameController, LobbyController, PlayController"] --> GS["GameService<br/>черновики, публикация"]
    Ctl --> LS["LobbyService<br/>открытие, вход, кик, закрытие"]
    Ctl --> PS["PlayService<br/>фасад и транзакции игры"]
    LS -->|"publishFresh"| GS
    PS --> PR["PlayRepository<br/>общие SQL-операции"]
    PS --> CR["PlayViewReader / JeopardyViewReader<br/>role-aware DTO"]
    PS --> M["modes: Quiz, Jeopardy, Market, Auction, Roulette, Case"]
    PS --> DB["DynamicBalance"]
    PS --> RS["RankingSnapshotRepository"]
    PS --> PC["PublishedQuestionCache"]
    M --> R["rules: EconomyRules, AuctionRules, CaseRules"]
    SCH["PlayDeadlineScheduler (1 c)"] --> PS
```

- **`GameService`** — CRUD черновиков (`DRAFT_ROWS` собирает мероприятие из `events`, `event_draft_*`), сохранение с проверкой `revision` под `FOR UPDATE`, публикация (`publish`, `publishFresh`) в `event_versions` и `event_version_*`. При публикации коллекции блокируются транзакционными advisory-блокировками в отсортированном порядке ID (чтобы избежать взаимоблокировок), карточки копируются в `event_version_questions`/`event_version_options` (JSONB + строки вариантов), для «Своей игры» — категории и стоимости, для аукциона/рулетки/кейса/рынка — собственные таблицы настроек. Если `publish` вызван повторно на той же ревизии и это не `fresh`, возвращается текущий черновик.
- **`GameVersionWriter`** записывает снимок версии и этапов в той же транзакции. Проверка ревизии, порядок блокировок и переключение опубликованной версии координируются в `GameService`.
- **`GameDraftReader`** читает черновики владельца и настройки их этапов; `GameService` сохраняет прежний публичный интерфейс чтения и управления черновиками.
- **`LobbyService`** — открытие сессии (`open`), список активных сессий хоста, кик, закрытие, вход гостя/аккаунта, чтение лобби, выход. Открытие и замена комнаты, валидация снимка и создание `game_sessions` выполняются одной транзакцией. Коды — 6 цифр с повтором до 32 раз при конфликте `join_code`. Вместимость — 30 мест. Статус `LOBBY` истекает через 2 часа. Гостевой токен выводится как `HMAC-SHA256(serverKey, "67cards:lobby-player:v1:" + sessionId + ":" + requestId + ":" + secret)` в base64url (43 символа), в БД хранится SHA-256-хэш. `joinAccount` использует имя из профиля (обрезается до 80 code points) и уникальное место на `(session_id, user_id)`.
- **`PlayService`** — единая точка входа для команд и чтения игры: старт, ручные корректировки, настройки автоперехода, следующие раунды, закрытие раунда, разрешение рынка, команды всех режимов, выдача изображений/видео. Хранит экземпляры `PlayRepository`, `PlayViewReader`, `JeopardyViewReader`, шести mode-классов (создаются вручную в конструкторе, не являются Spring-бинами).
- **`PlayViewReader`** и **`JeopardyViewReader`** — строят проекции состояния с учётом роли: правильный вариант и изображение вопроса раскрываются только в `RESULT`, в `PREPARING` вопрос скрыт, для «Своей игры» ведущий видит ответ в `OPEN`/`AWAIT_RESULT`, игрок — нет; поля вроде `marketStats` и `pool` зависят от `showPool`, персональные ставки и `availableBalance` — только для конкретного игрока.
- **`AvatarRegistry`** — `ConcurrentHashMap` в памяти процесса для выбранных аватаров игроков; в БД не пишется, после перезапуска фронтенд подставляет запасной аватар.
- **`JeopardyBuzzer`** — отдельный `@Service` с `@Transactional` для регистрации нажатий «Готов»: берёт `FOR UPDATE` на `game_sessions`, проверяет токен, повторно возвращает прежнюю квитанцию при повторе, назначает позицию `count + 1` и время `clock_timestamp()`.
- **`LobbyJoinLimiter`** — синхронный in-memory лимитер попыток входа: 60 в минуту на адрес клиента и 1200 в минуту суммарно; при превышении `429`. Рассчитан на один экземпляр backend.

### 2.5.2. Цикл сессии и раунда

1. **Открытие лобби.** `LobbyService.open` блокирует строку пользователя и мероприятия, помечает просроченные лобби `EXPIRED`, проверяет активные сессии владельца (если есть другая или передан `replaceExisting`, закрывает прежние), вызывает `GameService.publishFresh`, вставляет `game_sessions` со статусом `LOBBY`, копирует настройки автоперехода из версии.
2. **Вход игроков.** `POST /api/lobby/join` или `POST /api/sessions/join`; блокировка строки сессии `FOR UPDATE` сериализует вход, назначение места и проверку вместимости. Повтор с тем же `requestId` и тем же именем/секретом возвращает того же игрока.
3. **Старт.** `PlayService.start` (только владелец; статус `LOBBY`, лобби не истекло, есть активные игроки) начисляет каждому `game_score_entries` с `kind='INITIAL'` (`ON CONFLICT DO NOTHING`), переводит сессию в `RUNNING` и вызывает `openNext`.
4. **Открытие раунда (`openNext`).** Читает упорядоченный список этапов версии (для `QUIZ` — пары этап/вопрос по позициям). Для `AUCTION` открывает следующий лот, для `JEOPARDY` — поле `BOARD` или следующий вопрос, для `CASE`, `ROULETTE`, `QUIZ`/`MARKET` создаёт `game_rounds` в фазе `PREPARING` с временем открытия `dbNow() + 6 секунд` и дедлайном `opensAt + seconds`. Если элементы закончились — сессия переходит в `FINISHED`.
5. **Переход `PREPARING → OPEN`.** При обработке наступившего срока: для `CASE` выполняется `settleCase` (автоматический кейс), для остальных фаза меняется на `OPEN`.
6. **Команды игроков.** Каждая команда берёт `FOR UPDATE` на `game_sessions` (`lockRunning`), проверяет токен игрока, при необходимости досрочно закрывает раунд (`settleDue`), проверяет `roundId`, фазу, дедлайн и лимиты, записывает действие и при необходимости сразу рассчитывает результат (например, все ответили в викторине).
7. **Закрытие раунда.** По дедлайну, по условию «все ответили/проголосовали», по команде ведущего (`next`, `closeRound`, `resolve`, `closeAuction`, `spin`) или из планировщика вызывается `settleDue`. Раунд получает фазу `RESULT`, `result`/`result_at`, начисления в журнал; для многих механик вызывается `DynamicBalance.draw`.
8. **Следующий раунд.** `next` принимает ожидаемый `roundId`: повтор уже принятой команды не сдвигает игру, а возвращает текущее состояние; продвижение возможно только из `RESULT`.
9. **Автопереход.** Настройки `auto_advance_seconds` (3–120 с) и `auto_advance_delay` хранятся в `game_sessions`; ведущий может менять их в лобби и игре через `/sessions/{id}/auto-advance`. Автоматический переход реализован только для результата `QUIZ` с вопросом и выполняется в `PlayDeadlineScheduler` → `PlayService.settleTimed`.

Фазы раунда: `BOARD` (только поле «Своей игры»), `PREPARING`, `OPEN`, `AWAIT_RESULT` (приём закрыт, результат ещё не объявлен), `RESULT`.

### 2.5.3. Режимы (`engine.modes`)

Все mode-классы (`QuizMode`, `MarketMode`, `AuctionMode`, `RouletteMode`, `CaseMode`, `JeopardyMode`) находятся в `backend/src/main/java/com/cards/modules/games/engine/modes`, не являются Spring-бинами и исполняются внутри транзакции, открытой `PlayService`.

| Режим | Чтение/команды | Расчёт и особенности |
|---|---|---|
| `QuizMode` | `answer` (один вариант или список), `settle`; `checkSelection` проверяет допустимость вариантов и правило `ANY`/`ALL`; повтор с тем же ответом идемпотентен, другой ответ — `409` | Таймер: ответ принимается только в `OPEN` и до `deadline` (`dbNow()`). Закрытие по дедлайну или когда ответили все активные игроки. Начисление — `EconomyRules.quiz(correct, points, bonus, wrongPenalty, elapsed, duration)`, к положительной награде применяется `DynamicBalance.reward`, затем `DynamicBalance.draw` |
| `MarketMode` | `bet` (ставка на исход 0/1, `expectedRevision`, `allowChange`), `resolve` (ведущий выбирает исход), `revealPresetMarket`, `startMarketVideo`, `finishMarketVideo`, `marketVideo` | Ставка хранится в `game_market_bets` с `revision`; при `expectedRevision != revision` — `409`; проверяются `minBet` и доступный баланс с учётом другой ставки. Расчёт — `EconomyRules.market`: банк распределяется пропорционально ставкам на угаданный исход, остатки детерминированно распределяются по UUID; предусмотрены политики `NONE`/`REWARD`/`PENALTY`/`RETURN` для «никто не угадал» и «нет ставок». Исход может быть предустановлен (`preset_outcome`); при наличии видео его нужно запустить/завершить или пропустить |
| `AuctionMode` | `auctionBid` (идемпотентность по `commandId`), `auctionClose`; `closeAuctionRound`; открытие лота `openAuction` | Минимальная следующая ставка — `AuctionRules.minimumBid`: первая равна `startPrice`, далее текущая + шаг (линейный или экспоненциальный). Ставка ограничена балансом. В режиме `TIMED` ставка в последние `extensionSeconds` продлевает дедлайн по `AuctionRules.extendedDeadline`; в `HOST` — закрытие только ведущим. Побеждает максимальная ставка активного игрока, сумма списывается записью `AUCTION`, победитель сохраняется в `game_auction_rounds` |
| `RouletteMode` | `rouletteBet` (тип `NUMBER`/`RED`/`BLACK`/`EVEN`/`ODD`, число 0–36 только для `NUMBER`, `commandId`), чтение состояния | Не более 100 ставок на игрока за раунд, проверка минимальной ставки, свободного баланса и предела возможной выплаты (`BigDecimal`). Исход — взвешенный случайный выбор по 37 секторам (`SecureRandom`), выплата = `amount × multiplier` с округлением вниз, убыток — вся ставка; затем `DynamicBalance.draw` |
| `CaseMode` | `spinCase` (только `HOST`), `openCase`; чтение с разделением на ведущего и игрока | Каждому активному игроку — независимый взвешенный выбор сектора (`CaseRules.pick`); `POINTS` — фиксированная сумма, `PERCENT` — случайный процент из диапазона от баланса (`CaseRules.percent`, `percentDelta`). Положительный результат проходит `DynamicBalance.reward`; запись в `game_case_results` с `ON CONFLICT DO NOTHING` гарантирует однократное начисление. Режим `AUTO` рассчитывается после общего отсчёта, `HOST` ждёт команду |
| `JeopardyMode` | `selectJeopardy` (ведущий), `selectJeopardyPlayer` (голос или очередь), `closeJeopardyVote`, `readyJeopardy` → `JeopardyBuzzer`, `judgeJeopardy`, `answerJeopardy`; чтение через `JeopardyViewReader` | Выбор вопроса: `HOST`, `VOTE` (закрытие вручную ведущим или когда проголосовали все — `ALL`) или `ROUND_ROBIN` (следующий по месту за столом). После 6-секундной подготовки — `OPEN`. Очерёдность ответа — по позиции нажатия «Готов»; неверный ответ передаёт право следующему нажавшему; если ответивших нет и ведущий фиксирует неверный ответ — раунд завершается. Верный ответ начисляет `points × manual_bonus_percent / 100` (плюс `DynamicBalance.reward`), неверный — штраф `wrong_penalty` (если не задан — стоимость вопроса). Примечание: `PlayRepository.questionAnswerMode()` сейчас всегда возвращает `"MANUAL"`, поэтому ветка выбора вариантов `CHOICE` в коде присутствует, но фактически не включается |

### 2.5.4. Чистые правила и динамический баланс

- **`EconomyRules`** — расчёт викторины и рынка; целочисленная арифметика с проверкой переполнения (`Math.multiplyExact`/`addExact`), детерминированное распределение остатков (сортировка по остатку и UUID).
- **`AuctionRules`** — минимальная ставка, шаг, продление дедлайна.
- **`CaseRules`** — выбор сектора по весам, процент и процентная дельта через `BigInteger`.
- **`DynamicBalance`** — вызывается внутри транзакции с удерживаемой блокировкой сессии. `reward(session, round, player, amount)` для положительной суммы читает снимок рангов раунда (`game_round_rank_snapshot`), штраф лидера и бонус отстающему из `event_version_rank_modifiers` и возвращает `amount × (100 − penalty) × (100 + bonus) / 10000` (через `BigInteger`, без плавающей арифметики). `draw(session, round)` при включённом `reduction_enabled` и отрыве лидера строго выше `lead_threshold_percent` от второго места бросает кубик 1..6 (`SecureRandom`); если `face <= reduction_faces`, баланс лидера делится пополам, пишется `game_leader_draws` и запись `LEADER_DRAW` в журнал. Повторный бросок в том же раунде исключён проверкой и частичным уникальным индексом.
- Снимок рангов на начало раунда пишется `RankingSnapshotRepository.snapshot` (Hibernate): равные балансы получают одинаковый ранг с пропусками, существующие записи не дублируются.

### 2.5.5. Планировщик

`PlayDeadlineScheduler` (`@Scheduled(fixedDelay = 1000)`) раз в секунду выбирает до 200 сессий с наступившими сроками: `OPEN` с `deadline <= clock_timestamp()`, `PREPARING` с `opened_at <= clock_timestamp()`, а также `RESULT` викторины с истёкшим `auto_advance_seconds`. За один проход обрабатывается не более 50 сессий; ошибка по сессии откладывает её повтор на 30 секунд (`retryAfter`). Для каждой сессии вызывается `PlayService.settleTimed`, который ставит `SET LOCAL lock_timeout = '250ms'`, берёт блокировку сессии и рассчитывает просроченный раунд, чтобы «занятая» комната не задерживала остальные. Читающие запросы (`hostView`, `guestView`, состояние режимов) при `needsSettlement()` сами инициируют `settleLocked`, поэтому просрочка закрывается и без планировщика; планировщик нужен для закрытия раундов без активных клиентов и после перезапуска.

## 2.6. Транзакции, блокировки, идемпотентность и время

| Механизм | Реализация в коде |
|---|---|
| Сериализация команд комнаты | `SELECT ... FROM game_sessions WHERE id=? FOR UPDATE` в `PlayRepository.lock`/`lockRunning`/`hostLock`, `JeopardyBuzzer.press`, `LobbyService` (`FOR UPDATE OF s`, `FOR UPDATE` на строку сессии) |
| Сериализация открытия мероприятий ведущего | `FOR UPDATE` на `users` и `events` в `LobbyService.open`, проверка ревизии мероприятия под блокировкой |
| Защита контента коллекции и публикации | Транзакционные advisory-блокировки `pg_advisory_xact_lock(hashtextextended(?, 674321))` в `DeckContentLock.lock` и `GameService.publish` |
| Оптимистическая блокировка черновика | `events.revision` + ожидаемая ревизия в `SaveRequest`, `PublishRequest`, проверка под `FOR UPDATE` в `GameService.lockDraft` |
| Блокировка без ожидания читателей | `PlayService.inRead` — `readOnly`, `REPEATABLE_READ`; команды записи — через `@Transactional`/`writeTx` |
| Идемпотентность ставок и команд | `commandId` (UUID) как ключ: `game_auction_bids.id`, `game_roulette_bets.id`, `game_manual_adjustments.id`; при повторе с тем же содержимым возвращается текущее состояние, при другом содержимом — `409`. `game_market_bets` использует `ON CONFLICT (round_id, player_id, outcome) DO UPDATE ... revision+1` и проверку `expectedRevision` |
| Повторное открытие/закрытие раунда | Команды ведущего (`next`, `closeRound`, `resolve`, `auctionClose`, `spinCase`, `judgeJeopardy`) сверяют ожидаемый `roundId`; повтор на уже обработанном раунде возвращает состояние без повторного эффекта |
| Защита журнала баллов | `game_score_entries` — единственный источник баланса; вставки идут через `ON CONFLICT DO NOTHING`/проверку результата, а частичные уникальные индексы запрещают дубли: `INITIAL` — один на игрока, `QUIZ`/`MARKET` — один на `(round, player, kind)`, `ROULETTE`/`JEOPARDY` — один на `(round, player)`, `LEADER_DRAW` — один на раунд |
| Дедупликация входа в лобби | `session_players.join_request_id` + детерминированный токен из `requestId` и секрета; повтор возвращает того же игрока или `409`/`410` при конфликте/кике |
| Серверное время | `clock_timestamp()` / `repository.dbNow()` для дедлайнов, времени получения ответа и нажатия; абсолютные `opened_at`, `deadline`, `result_at`; клиенту передаётся `serverNow` в `View` и состояниях режимов; продление дедлайна и расчёт скорости используют только серверные отметки |

## 2.7. Аутентификация и авторизация

### JWT и refresh-токены

- **Access-токен**: JWT HS256, issuer `cards-api`, TTL по умолчанию `PT15M` (`app.jwt.access-token-ttl`). Claims: `sub` (email), `uid` (`users.id`), `role` (`ROLE_USER`), `iat`, `exp`. `CurrentUserService` сначала ищет пользователя по `uid`, и только потом по email — чтобы смена почты не ломала старые токены.
- **Refresh-токен**: непрозрачная случайная строка (32 байта, base64url, TTL `P30D`), в PostgreSQL (`refresh_tokens`) хранится только SHA-256-хэш. При каждом `/api/auth/refresh` токен ротируется в рамках семейства (`family_id`) под `FOR UPDATE`; предъявление уже использованного/отозванного токена отзывает всё семейство (`InvalidRefreshTokenException` → `401`). `/api/auth/logout` отзывает семейство текущего устройства; смена пароля отзывает все refresh-токены пользователя. Устаревшие записи чистит `@Scheduled` раз в 6 часов.
- **Пароли**: `BcryptSha256PasswordEncoder` реализует совместимый с Passlib формат `$bcrypt-sha256$v=2,t=2b,r=10$...`: HMAC-SHA256 с bcrypt-солью, затем bcrypt 2b с 10 раундами; старые bcrypt-хеши проверяются legacy-энкодером. В `UpdateProfileRequest` пароли хранятся в `char[]` и обнуляются в `finally`; JSON-парсер и строковые DTO (`LoginRequest`, `RegisterRequest`) могут создавать копии — см. `docs/HANDBOOK.md`.
- **Публичные и защищённые маршруты**: см. `SecurityConfig`. `/api/auth/**` публичен; лобби и игровые команды игрока доступны без JWT, но требуют корректный `X-Player-Token`, проверяемый по хэшу в `session_players`; остальные запросы требуют JWT. Роль `ADMIN` зарезервирована и логикой не используется.
- **Гостевой токен игрока**: не JWT; HMAC-вывод из серверного ключа (того же `SecretKey`, что и для JWT, но с префиксом домена `67cards:lobby-player:v1:`) от `sessionId`, `requestId` и клиентского секрета. В БД — только SHA-256-хэш (`session_players.token_hash`); сравнение хэшей при повторе входа — через `MessageDigest.isEqual`.
- **CORS и заголовки**: разрешённые origins берутся из `app.cors.allowed-origins` (список через запятую), методы `GET/POST/PUT/PATCH/DELETE/OPTIONS`, заголовки `*`, `allowCredentials=true`, `maxAge=3600` для кэширования preflight. CSRF отключён, так как аутентификация stateless и выполняется по `Authorization`/`X-Player-Token`, а не по cookie. Собственный CSP backend не выставляет: CSP и security-заголовки статического фронтенда настраиваются `nuxt-security` в `frontend/nuxt.config.ts` (`contentSecurityPolicy`, `img-src`/`media-src` с `blob:`); медиа-ответы backend дополнительно выставляют `Cache-Control: no-store` и `X-Content-Type-Options: nosniff`.
- **Rate limiting**: на backend реализован только `LobbyJoinLimiter` для `POST /api/lobby/join` и `POST /api/sessions/join` — 60 попыток/мин на адрес клиента (`request.getRemoteAddr()`, без учёта `X-Forwarded-For`), 1200/мин всего, ответ `429` с `Retry-After: 60`. Ограничения частоты входа в аккаунт и других чувствительных действий в коде нет; возможные направления развития описаны в [карте рисков](./10-risks-and-roadmap.md).

## 2.8. Ошибки и единый формат ответа

Основной формат ошибки — `{ "message": "..." }` (`GlobalExceptionHandler.ErrorResponse`). Исключения переводятся в HTTP в одном месте (`GlobalExceptionHandler`) либо локальными `@ExceptionHandler` для игровых и профильных исключений.

| Исключение / условие | HTTP | Тело / особенность | Где обрабатывается |
|---|---|---|---|
| `MethodArgumentNotValidException` | 400 | `message` = `"field: текст"` по первой ошибке | `GlobalExceptionHandler` |
| `InvalidProfile` (ручная валидация `UpdateProfileRequest`) | 400 | `message` = `"field: текст"` | `ProfileController` |
| `AuthenticationException` | 401 | `"Неправильный логин или пароль"` | `GlobalExceptionHandler` |
| `InvalidRefreshTokenException` | 401 | сообщение исключения | `GlobalExceptionHandler` |
| `NotFoundException` | 404 | сообщение | `GlobalExceptionHandler` |
| `AccessDeniedException` | 403 | сообщение | `GlobalExceptionHandler` |
| `IllegalArgumentException` | 409 | сообщение (например, дубль email, ошибки публикации) | `GlobalExceptionHandler` |
| `LobbyException(status, message)` | статус из исключения (`400`, `401`, `404`, `409`, `410`, `429`, `503` и др.) | `{ message }`, `Cache-Control: no-store`; для `429` добавляется `Retry-After: 60` | `@ExceptionHandler` в `LobbyController`, `PlayController`, `GameImageController`, `MarketVideoController` |
| `ResponseStatusException` из `ImageStorage`/`MarketVideoStorage` | `429` | сообщение Spring (например, «Загрузка изображений занята») | стандартная обработка Spring |
| Нет токена / невалидный JWT | 401 | стандартный ответ Spring Security | до контроллера |

Для игровых `View`-запросов ошибки и успешные ответы отдаются с `Cache-Control: no-store`. Конфликты состояния игры (не тот `roundId`, раунд уже завершён, ставка устарела, исход уже зафиксирован, нет прав) выражаются через `LobbyException` со статусом `409` и понятным русским сообщением.

## 2.9. Медиа в backend

### Изображения

- `ImageStorage` (Garage S3, бакет `cards-images`, path-style, ключ `scope + "/" + uuid + ".webp"`): проверка размера до 10 МиБ, формата JPEG/PNG и числа пикселей до 20 млн через `ImageIO`, декодирование (снимает метаданные), временный PNG, вызов `cwebp -quiet -q 82`, загрузка WebP в S3. Одновременно обрабатывается не более двух изображений (`Semaphore(2)`, при занятости — `429`), таймаут `cwebp` — 30 секунд. При отсутствии объекта в S3 — `NotFoundException` (404).
- `ImageController`:
  - `POST /api/decks/{deckId}/images` — только владелец коллекции (`AccessService.getDeckForWrite`), scope `decks/<24hex>`;
  - `GET /api/decks/{deckId}/images/{imageId}` — чтение по правилам коллекции;
  - `POST /api/events/{eventId}/images` и `GET /api/events/{eventId}/images/{imageId}` — только владелец мероприятия (`GameService.get`), scope `events/<uuid>`;
  - ответ — `image/webp`, `no-store`, `nosniff`.
- `GameImageController` — выдача изображений участникам игры через `PlayService.hostImage`/`guestImage`: проверяется роль, статус сессии и видимость именно текущего раунда (`PlayService.currentImage`: изображение лота аукциона, изображение вопроса только в `RESULT`, изображение рынка вне `PREPARING`/скрытого поля «Своей игры»); любое другое изображение — 404.
- Замена/удаление изображения карточки не удаляет старый объект из Garage, поскольку на него может ссылаться опубликованная версия; сборка мусора в Garage не реализована (`docs/DOCKER.md`).

### Видео раскрытия рынка

- `MarketVideoStorage`: загрузка `POST /api/events/{eventId}/market-videos` (multipart, поле `file`) с проверкой владельца мероприятия; файл до 50 МиБ, MP4, кодек H.264 и длительность 1–300 секунд проверяются `ffprobe` (таймаут 15 секунд, предварительная проверка заголовка `ftyp`), затем объект кладётся в S3 по ключу `events/<eventId>/videos/<id>.mp4` и в `market_video_assets` пишется `duration_ms`, `size_bytes`. Одновременно обрабатывается не более двух загрузок (`Semaphore(2)`).
- Выдача `GET /api/sessions/{id}/game/market/videos/{videoId}` доступна только ведущему (`PlayService.marketVideo` → `MarketMode.marketVideo`): сессия в `RUNNING`, текущий раунд — рынок в фазе `AWAIT_RESULT` с уже запущенным показом (`game_market_reveals`), и запрошенный `videoId` совпадает с видео этапа. Поток отдаётся с `video/mp4`, `no-store`, `nosniff`, без поддержки Range-запросов. Завершение/пропуск ролика проверяется по серверному времени (`started_at + duration_ms`).
- Неиспользуемые видеообъекты автоматически не удаляются.

## 2.10. Жизненный цикл HTTP-запроса

```mermaid
sequenceDiagram
    participant B as Браузер (Nuxt useApi)
    participant N as Nuxt route / CORS
    participant F as SecurityFilterChain
    participant C as Controller + @Valid
    participant U as CurrentUserId / токен игрока
    participant S as Service / PlayService / Mode
    participant D as PostgreSQL / MongoDB
    participant R as Redis
    participant G as Garage S3

    B->>N: fetch(endpoint, headers)
    Note over B: Authorization: Bearer (аккаунт)<br/>или X-Player-Token (игрок)
    N->>F: HTTP-запрос
    F->>F: CORS, JWT-декодер → Authentication (claim role)
    alt публичный /api/lobby/** без JWT
        F->>C: пропуск (токен игрока проверит сервис)
    else защищённый маршрут без валидного JWT
        F-->>B: 401
    else аутентифицирован
        F->>C: передача запроса
    end
    C->>C: Jakarta Validation DTO
    C->>U: getCurrentUserId() или hash(X-Player-Token)
    C->>S: бизнес-вызов
    alt игровая команда
        S->>D: BEGIN; SELECT ... FOR UPDATE на game_sessions
        S->>D: проверки, INSERT/UPDATE (ON CONFLICT, ledger)
        S->>R: чтение/запись кэша вопроса (необязательно, ошибки игнорируются)
        S->>D: COMMIT
    else чтение игры
        S->>R: PublishedQuestionCache.get(...)
        R-->>S: cached JSON или промах
        S->>D: REPEATABLE READ снимок (если нужен)
    end
    opt медиа
        S->>G: getObject (изображение/видео)
        G-->>S: байты / поток
    end
    S-->>C: DTO / View / состояние режима
    C-->>B: 200 JSON + Cache-Control: no-store
    Note over C,B: ошибки → GlobalExceptionHandler / LobbyException → { message } + статус
```

## 2.11. Что реализовано, а что запланировано

**Реализовано в текущем коде:** REST API для аккаунтов и профиля, библиотеки коллекций/карточек/категорий, черновиков и публикации мероприятий, лобби, шести механик, ручных корректировок баллов, настроек автоперехода, медиа; серверный планировщик дедлайнов; кэш недавних коллекций и опубликованных вопросов; refresh-токены с ротацией и отзывом семейства; загрузка изображений через `cwebp` и видео через `ffprobe`; демо-данные.

**Запланировано / не реализовано (не считать существующим):**

- WebSocket/WSS и push-обновления не реализованы: клиенты опрашивают REST-состояние (интервалы около 1 с в игре и около 3 с в лобби; детали — в [главе о живых играх](./04-live-games.md)). Возможное сокращение нагрузки описано в [карте рисков](./10-risks-and-roadmap.md).
- Снимок активной комнаты в Redis с версией и TTL, присутствие игроков, rate limiting через Redis и очередь дедлайнов на `ZSET` не реализованы; направления развития перечислены в [карте рисков](./10-risks-and-roadmap.md).
- Пауза раунда/сессии и отдельный архив финала в MongoDB упоминаются в исходных требованиях, но в текущих контроллерах и сервисах не реализованы; это ограничение отмечено в [главе о живых играх](./04-live-games.md).
- Совместное редактирование, выдача прав на коллекции другим пользователям, отдельные финальные снимки и очистка неиспользуемых медиа — отсутствуют (см. `docs/HANDBOOK.md`, `docs/DOCKER.md`).
- Дедлайн-лимитер входа в аккаунт и защита от перебора пароля на backend отсутствуют (есть только in-memory лимитер входа в лобби).
- Выбор вариантов в «Своей игре» (`CHOICE`) присутствует в коде режима/чтения, но `PlayRepository.questionAnswerMode()` возвращает `"MANUAL"`, поэтому фактически используется ручная оценка ведущим.

## Связанные разделы

- [01. Продукт и контекст системы](./01-product-and-context.md)
- [03. Хранилища данных](./03-data-storage.md)
- [04. Живые игры](./04-live-games.md)
- [05. Frontend](./05-frontend.md)
- [06. API и безопасность](./06-api-and-security.md)
- [07. Развёртывание, эксплуатация и публикация](./07-deployment-and-ops.md)
- [08. Тестирование](./08-testing.md)
- [09. Архитектурные решения](./09-decisions.md)
- [10. Риски и развитие](./10-risks-and-roadmap.md)
