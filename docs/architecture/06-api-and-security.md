# 06. API и безопасность

Раздел описывает HTTP-контракт 67 Cards, способы аутентификации (аккаунт, игрок-гость, ведущий/владелец), правила доступа, идемпотентность игровых команд, ограничения безопасности и то, как фронтенд обращается к backend. Источники истины — контроллеры и сервисы `backend/src/main/java/com/cards`, конфигурация Spring (`bootstrap/`, `application.properties`), миграция `V1__baseline.sql`, конфигурация Nuxt и клиент API во `frontend/app`.

## 6.1. Общие соглашения API

### База и формат

- Все REST-маршруты начинаются с `/api`; версионирования `/api/v1` в коде нет. Маршруты объявлены в контроллерах (`@RequestMapping("/api...")`) и продублированы для фронтенда в `frontend/app/utils/apiEndpoints.ts` (пути для медиа и часть query-параметров формируются в компонентах).
- Внутри Compose backend слушает порт `8080`, наружу опубликован `127.0.0.1:16768` ([docker-compose.yml](../../docker-compose.yml)). При локальной разработке фронтенд на `127.0.0.1:3000` проксирует `/api/**` на `http://127.0.0.1:16768/api/**` ([nuxt.config.ts](../../frontend/nuxt.config.ts)).
- JSON-запросы и ответы — `application/json`; загрузка файлов — `multipart/form-data` с частью `file`; выдача изображений — `image/webp`, видео — `video/mp4`.
- Идентификаторы: мероприятия, версии, сессии, раунды, игроки, команды (`commandId`), изображения и видео — `UUID`; `deckId`/`cardId`/`categoryId` — строковые идентификаторы MongoDB (`deckId` в медиа-маршрутах проверяется регулярным выражением `[a-fA-F0-9]{24}`, см. `ImageController.deckScope`).
- Времена в DTO — ISO-8601 (`Instant`), отсчёт времени и исходы определяются сервером; в игровых снимках передаётся `serverNow`.

### Swagger и OpenAPI

- Подключён `springdoc-openapi-starter-webmvc-ui:3.1.1`; метаданные, контакт, лицензия,
  канонические теги и схемы безопасности `bearerAuth`/`playerToken` задаются в
  `bootstrap/OpenApiConfig`.
- `SecurityConfig` разрешает без JWT `/swagger-ui/**`, `/swagger-ui.html`,
  `/v3/api-docs/**` и `/v3/api-docs.yaml`. Отключение или ограничение Swagger в
  production отдельным флагом пока не реализовано — это открытый эксплуатационный вопрос.
- Все 82 операции контроллеров снабжены `@Operation`/`@ApiResponses`; у операций есть
  описания параметров, тел запросов, примеры и описания DTO-схем. Интерактивный UI:
  `http://127.0.0.1:16768/swagger-ui/index.html`; JSON:
  `http://127.0.0.1:16768/v3/api-docs`.
- Снимок для портала хранится в `docs-portal/snapshots/0.0.1/openapi.json` и
  проверяется `docs-portal/scripts/check-openapi.mjs` (82 операции, описания,
  ответы, параметры, requestBody, примеры и схемы). Обзор API и порядок обновления
  снимка — в [`docs/api/README.md`](../api/README.md).

### DTO и валидация

- Входные/выходные контракты — в основном Java `record` с Jakarta Validation (`@Valid`, `@NotNull`, `@NotBlank`, `@Size`, `@Min`, `@Max`, `@Pattern`, `@Email`, `@AssertTrue`). Примеры: `GameModels`, `LobbyModels`, `PlayController` (вложенные record-запросы), `RegisterRequest`, `LoginRequest`.
- Есть исключение: `UpdateProfileRequest` — обычный класс с `char[]` для паролей; валидация выполняется вручную через `Validator` в `ProfileController.update`, а массивы паролей очищаются в `finally` (`clearPasswords()`).
- Ошибки доменных правил, выраженные `IllegalArgumentException` (включая ошибки `ImageStorage`/`MarketVideoStorage` и проверки `LobbyService`/`GameService`), отображаются в **409 Conflict**, а не в 400. Это важно при трактовке ответов API.
- Некорректный/нечитаемый JSON даёт **400** средствами Spring MVC (перехватчика в `GlobalExceptionHandler` для `HttpMessageNotReadableException` нет); это зафиксировано HTTP-тестами (`RegistrationHttpTest`, `CardHttpTest`).

### Формат ошибок

`GlobalExceptionHandler` (`backend/.../commons/web/GlobalExceptionHandler.java`) возвращает единое тело:

```json
{ "message": "текст ошибки" }
```

| Исключение | HTTP | `message` | Примечание |
|---|---|---|---|
| `MethodArgumentNotValidException` | 400 | `"<поле>: <сообщение>"` (первая ошибка) | нарушение Bean Validation на `@Valid` |
| `AuthenticationException` | 401 | `"Неправильный логин или пароль"` | неуспешный вход |
| `InvalidRefreshTokenException` | 401 | `"Сессия истекла. Войдите снова."` | неизвестный, истёкший, отозванный или повторно предъявленный refresh-токен |
| `NotFoundException` | 404 | сообщение | сущность не найдена (в т.ч. чужая приватная колода/чужое мероприятие/чужая игра) |
| `AccessDeniedException` | 403 | сообщение | нет прав на запись/чтение (колоды, `getDeckForWrite`) |
| `IllegalArgumentException` | 409 | сообщение | доменные конфликты и валидация сервисов/медиа |
| `InvalidProfile` (локальный обработчик `ProfileController`) | 400 | `"<поле>: <сообщение>"` | ручная валидация PATCH профиля |

Дополнительно:

- `LobbyException` имеет собственный HTTP-статус и обрабатывается локально в `LobbyController` (включая заголовок `Retry-After: 60` для 429), `PlayController`, `GameImageController` и `MarketVideoController`. Используемые статусы: 400 (некорректное имя/заголовки входа), 401 (недействительный токен игрока/секрет входа), 404 (код/приглашение/игра/игрок не найдены), 409 (конфликт состояния/повтор команды), 410 (игрок удалён/покинул/лобби истекло/игра закрыта), 429 (лимит входов), 503 (не удалось выделить код комнаты).
- Ошибки Spring Security (отсутствующий/просроченный/неподписанный Bearer JWT на защищённом маршруте) возвращаются фильтром до контроллера: 401 без JWT и, как правило, 401/403 при невалидном токене; тело не обязано совпадать с `ErrorResponse`.
- `ResponseStatusException` (например, 429 при занятости обработчиков изображений/видео) обрабатывается стандартным обработчиком Spring и также не проходит через `GlobalExceptionHandler`.
- `GameImageController.error` возвращает `LobbyException` без `Cache-Control`, а `ImageController` не перехватывает `LobbyException` (он его и не бросает).

### Кэширование

Явный `Cache-Control: no-store` (через `CacheControl.noStore()`) выставлен:

| Где | Что покрывается |
|---|---|
| `UserController.me` | `GET /api/users/me` |
| `LobbyController` (`noStore`) | все успешные ответы `/api/sessions/**` и `/api/lobby/**` в этом контроллере, включая 204 у `leave`; ошибки `LobbyException` |
| `PlayController` (`noStore`) | все игровые GET/POST `/api/sessions/{id}/game/**`, `/api/sessions/{id}/auto-advance`, `/api/sessions/{id}/display/jeopardy`, `/api/lobby/{id}/game/**` и ошибки `LobbyException` |
| `MarketVideoController.stream` | поток `GET /api/sessions/{id}/game/market/videos/{videoId}`; ошибки `LobbyException` в этом контроллере |
| `ImageController.response` | все байтовые ответы изображений, включая `GameImageController` (хост и гость): `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `Content-Type: image/webp` |

Не выставляют `Cache-Control` явно: `/api/auth/**`, `PATCH/DELETE /api/users/me`, `DeckController`, `DeckCategoryController`, `CardController`, `GameController`, ответы загрузки `ImageController.upload*`/`MarketVideoController.upload`. Для публичной статики фронтенда Caddy на fallback-страницах выставляет `Cache-Control: no-cache` (`deploy/67-cards.caddy`).

## 6.2. Аутентификация и авторизация

### 6.2.1. Аккаунт: JWT access + refresh-токены

```mermaid
sequenceDiagram
  participant B as Браузер (Nuxt SPA)
  participant A as /api/auth
  participant DB as PostgreSQL
  B->>A: POST /login {email, password}
  A->>DB: users (bcrypt-sha256 hash)
  A->>DB: INSERT refresh_tokens (SHA-256 hash, family_id)
  A-->>B: 200 {accessToken, tokenType:"Bearer", refreshToken}
  B->>B: access JWT в cookie 67cards.token (NuxtAuth), refresh в cookie 67cards.refresh
  B->>A: POST /refresh {refreshToken}
  A->>DB: SELECT ... FOR UPDATE, отзыв старого, вставка нового в ту же family
  A-->>B: 200 {новый accessToken, новый refreshToken}
  B->>A: POST /logout {refreshToken?}
  A->>DB: отзыв всей family токена
  A-->>B: 204
```

**Access-токен**

- Передаётся заголовком `Authorization: Bearer <accessToken>`; схема `Bearer`, алгоритм HS256, issuer `cards-api`, срок жизни по умолчанию `PT15M` (`app.jwt.access-token-ttl`, переопределяется `JWT_ACCESS_TTL`).
- Claims: `sub` (email), `uid` (`users.id`), `role` (`ROLE_USER` или `ROLE_ADMIN`), `iat`, `exp`. `JwtService.generateAccessToken` берёт первую authority и кладёт в `role`; `SecurityConfig.jwtAuthenticationConverter` читает claim `role` без добавления префикса.
- Секрет `app.jwt.secret` (`JWT_SECRET`) — Base64; после декодирования должно быть не менее 32 байт, иначе приложение не стартует (`JwtConfig.jwtSecretKey`).
- `CurrentUserService` сначала использует claim `uid` (стабилен при смене email), и только при его отсутствии ищет пользователя по `sub`/email. Именно `CurrentUserService` — источник текущего пользователя для контроллеров (`CurrentUserId`).
- Сервер stateless: `SessionCreationPolicy.STATELESS`, form-login и httpBasic отключены, CSRF отключён (браузер не отправляет `Authorization` автоматически).
- Access-JWT не отзывается поштучно: после `/logout` или смены пароля ранее выданный access-токен остаётся валидным до истечения `exp` (до 15 минут), если им не перестали пользоваться на клиенте.

**Refresh-токены**

- Opaque-токен: 32 случайных байта `SecureRandom`, Base64URL без padding (43 символа). В PostgreSQL (`refresh_tokens`) хранится только SHA-256 хеш (`token_hash bytea UNIQUE`), а не сам токен.
- Срок жизни по умолчанию `P30D` (`app.jwt.refresh-token-ttl`, `JWT_REFRESH_TTL`). Каждая запись привязана к `user_id` и `family_id`; `refresh_tokens.user_id` ссылается на `users(id) ON DELETE CASCADE`.
- `POST /api/auth/refresh`: `RefreshTokenService.rotate` в транзакции блокирует строку (`SELECT ... FOR UPDATE`), помечает старую запись `revoked_at` и `replaced_by`, вставляет новую в ту же семью и возвращает новый refresh-токен. Истёкший токен помечается отозванным и отклоняется (401). Повторное предъявление уже отозванного/заменённого токена трактуется как компрометация: **отзывается вся семья** (`revokeFamilyRows`) и возвращается 401.
- `POST /api/auth/logout`: тело необязательно (`@RequestBody(required = false)`), валидация на нём не стоит. Если передан непустой `refreshToken`, отзывается вся семья этого токена; неизвестный/пустой токен безопасно игнорируется; всегда `204 No Content`. Другие устройства (другие семьи) остаются активными.
- Смена пароля в профиле вызывает `RefreshTokenService.revokeAllForUser(userId)` — отзываются все активные refresh-токены всех устройств. Регистрация создаёт пользователя с ролью `USER`.
- `@Scheduled` очистка `purgeExpired()` (fixedDelay `PT6H`, initialDelay `PT1M`) удаляет записи с `expires_at` старше 1 дня или `revoked_at` старше 30 дней; ошибки очистки проглатываются, чтобы не мешать работе.
- Удаление аккаунта (`DELETE /api/users/me`) удаляет пользователя; `refresh_tokens` исчезают каскадом FK `ON DELETE CASCADE`. Комментарий в `UserService.deleteAccount` о том, что «хранилище токенов ещё не реализовано», устарел относительно фактической схемы и `RefreshTokenService`.

**Пароли**

- `BcryptSha256PasswordEncoder` реализует формат Passlib `bcrypt_sha256` v2: HMAC-SHA256 от пароля с солью BCrypt, затем BCrypt cost 10 (`$bcrypt-sha256$v=2,t=2b,r=10$...`). Для старых хешей без префикса формата выполняется проверка обычным BCrypt (`legacy.matches`).
- Пароль не преобразуется в `String` в текущем формате (работа с `CharBuffer`/`ByteBuffer`), временные буферы очищаются; в `BcryptSha256PasswordEncoderTest` отдельно проверяется отсутствие `toString()` у входного `CharSequence`.
- Валидация: регистрация — `email` `@NotBlank @Email @Size(max=254)`, `username` `@NotBlank @Size(max=100)`, `password` `@NotBlank @Size(min=8, max=72)`; логин принимает только email и пароль; `email` не нормализуется по регистру и не обрезается; `username` при регистрации обрезается `.strip()`.
- `PATCH /api/users/me` меняет email или пароль только при совпадении `currentPassword`; `password` и `currentPassword` передаются как JSON-массивы символов/строки и очищаются в памяти после обработки. Пустой/пробельный `password` в PATCH трактуется как «не менять пароль» (но пустая строка как `char[0]` не проходит `@Size(min=8)` и даёт 400).

**Роли**

- В коде есть `Role.USER` и `Role.ADMIN`, роль попадает в JWT (`role`). Никаких `hasRole`, `@PreAuthorize`, `ADMIN`-маршрутов или проверок роли в коде нет: все административные полномочия фактически отсутствуют, а `anyRequest().authenticated()` требует лишь валидный JWT.

### 6.2.2. Игрок-гость: `X-Player-Token`

Гость (без аккаунта) и аккаунт, присоединившийся к лобби, получают токен игрока от `LobbyService`:

- **Токен** — Base64URL (без padding) от 32 байт, длина 43 символа; передаётся в заголовке `X-Player-Token` на гостевых маршрутах `/api/lobby/{id}/...`. Токен привязан к одной сессии: в `session_players` хранится только `token_hash` (SHA-256, 32 байта), выборка идёт по `session_id` + `token_hash` с проверкой `kicked_at IS NULL AND left_at IS NULL`.
- **Идемпотентный вход**: оба маршрута входа (`POST /api/lobby/join` и `POST /api/sessions/join`) требуют заголовки `X-Join-Request-Id` (UUID, проверяется версия 4) и `X-Join-Request-Secret` (Base64URL 32 байта). Из них, `sessionId` и серверного ключа (`SecretKey` из `JwtConfig`, доменное разделение префиксом `67cards:lobby-player:v1:`) выводится токен игрока через HMAC-SHA256. Повтор с теми же `requestId`+`secret` и тем же телом даёт тот же токен и того же игрока; `session_players` имеет уникальные ограничения `(session_id, join_request_id)` и `(session_id, token_hash)`.
- **Тело входа**:
  - гость: `LobbyModels.JoinRequest { code: "[0-9]{6}", name: NotBlank ≤80, inviteId?: UUID, avatar?: "avatar-(01..20)" }`;
  - аккаунт: `LobbyModels.AccountJoinRequest { code, inviteId?, avatar? }` — имя берётся из `users.username` (обрезается до 80 code points), сам маршрут `/api/sessions/join` требует `Authorization: Bearer` (аккаунт), а не токен игрока.
  - `name` гостя обрезается `.strip()`; пустое имя или управляющие символы (кроме пробелов) → 400.
- **Приглашение**: `inviteId` — UUID, создаваемый при открытии лобби и возвращаемый ведущему (`HostSession.inviteId`) и в QR/ссылке. Если `inviteId` передан, поиск комнаты идёт по паре `join_code = code AND invite_id = inviteId`; несовпадение → 404 «Код или приглашение недействительны». Без `inviteId` достаточно шестизначного кода (перебор ограничен `LobbyJoinLimiter`, см. 6.5).
- **Ответ входа**: `JoinResult { session: { id, players: [{id,name,avatar}], status }, playerId, token }`. Именно `token` затем отправляется как `X-Player-Token`.
- **Состояния входа**: новый игрок может войти только в `LOBBY` (иначе 404 «Игра уже началась»); повтор уже принятого запроса возвращает ту же посадку даже после старта игры, пока игрок не удалён/не вышел (иначе 410); для аккаунта повторный вход в `RUNNING` обновляет/возвращает существующую запись игрока, а не создаёт вторую (уникальный индекс `(session_id, user_id)`), при этом покинувший/удалённый игрок может вернуться только в `LOBBY`.
- **Ёмкость и срок**: до 30 активных мест (`seat 1..30`), срок жизни лобби 2 часа (`expires_at = created_at + 2h`), после истечения статус на чтении вычисляется как `EXPIRED` (410 при обращении гостя).
- **Аватар** хранится не в PostgreSQL, а в in-memory `AvatarRegistry` (ConcurrentHashMap `playerId -> avatar`); после перезапуска backend аватары игроков теряются. Это не влияет на права, но влияет на отображение.
- **Выход и удаление**: `POST /api/lobby/{id}/leave` с `X-Player-Token` проставляет `left_at` (идемпотентно, 204); `kick` ведущего проставляет `kicked_at`; `GET /api/lobby/{id}` при удалённом токене возвращает `status: KICKED` с пустым списком игроков, при `CLOSED` — пустой список и статус `CLOSED`, при `EXPIRED` — 410, при недействительном токене — 401.

### 6.2.3. Ведущий и владение

- Ведущий — аккаунт-владелец мероприятия (`events.owner_id`). Все `/api/sessions/{id}/game/**`, `/api/sessions/{id}`, `/api/sessions/active`, `open/close/kick`, `auto-advance`, `adjustments`, `display/jeopardy`, `images` хоста и `market/videos` проверяют владение:
  - `PlayRepository.ownsGame(id, owner)` / `hostLock` / `hostSession`: при несовпадении `events.owner_id` выбрасывается `LobbyException 404 «Игра не найдена»` (не 403, чтобы не раскрывать существование чужой игры);
  - `LobbyService` выбирает сессию с join `events` и `e.owner_id = ?`, иначе 404;
  - `GameService` читает/меняет черновики с `WHERE owner_id = ?`; чужое мероприятие выглядит как 404.
- Колоды и карточки: `AccessService.getDeckForRead` разрешает владельцу всё, а другому аутентифицированному аккаунту — только `isPublic = true`; иначе 403. `getDeckForWrite` — только владелец (иначе 403). Анонимного доступа к колодам/карточкам нет (`anyRequest().authenticated()`). Отсутствующая колода → 404.
- Мероприятия (`/api/events`): список и получение — только свои; публичного доступа к черновикам и чужим мероприятиям нет.
- `GET /api/sessions/active` — только активные сессии текущего владельца (статус `RUNNING` или неистёкший `LOBBY`).
- `/api/sessions/{id}/display/...` и сам экран `/sessions/:id/display`:
  - страница защищена клиентским middleware `auth` (требуется вход аккаунта, иначе редирект на `/auth/login`);
  - данные экран берёт хозяйственными GET-маршрутами (`/api/sessions/{id}`, `/api/sessions/{id}/game`, `/api/sessions/{id}/game/auction`, `.../roulette`, `.../case`, `/api/sessions/{id}/display/jeopardy`), каждый из которых на сервере требует владельца;
  - `GET /api/sessions/{id}/display/jeopardy` вызывает `hostSession(id, owner)` (владелец) и строит `JeopardyViewReader.read(id, false, null)` — проекцию «экрана», а не ведущего: `answer`, `correctOption`, `correctOptions` раскрываются только в фазе `RESULT`, `canAnswer=false`, нет `myVote`; список поля и счётчики голосов доступны;
  - экран почти полностью read-only, но не строго: при воспроизведении видео раскрытия рынка компонент `MarketRevealVideo` по окончании ролика отправляет `POST /api/sessions/{id}/game/market/video/finished` (ведущая команда) и получает обновлённый `GameView`. Остальные действия (старт, выбор, ставки, ответы) выполняет только панель ведущего/игрока;
  - любой другой авторизованный аккаунт на хозяйственных GET получит 404; в URL нет токена — для экрана нужен вход владельца в браузере (общий экран использует ту же сессию аккаунта).

### 6.2.4. Матрица доступа Spring Security

`SecurityConfig` (`backend/.../bootstrap/SecurityConfig.java`) разрешает без JWT (`permitAll`):

| Метод | Путь |
|---|---|
| любые | `/api/auth/**` |
| POST | `/api/lobby/join` |
| POST | `/api/lobby/{id}/leave` |
| GET | `/api/lobby/{id}` |
| GET | `/api/lobby/{id}/game` |
| GET | `/api/lobby/{id}/game/jeopardy` |
| GET | `/api/lobby/{id}/game/auction`, `/api/lobby/{id}/game/roulette`, `/api/lobby/{id}/game/case` |
| POST | `/api/lobby/{id}/game/auction/bid`, `/api/lobby/{id}/game/roulette/bet` |
| POST | `/api/lobby/{id}/game/jeopardy/ready`, `/api/lobby/{id}/game/jeopardy/answer`, `/api/lobby/{id}/game/jeopardy/select` |
| GET | `/api/lobby/{id}/game/images/{imageId}` |
| POST | `/api/lobby/{id}/game/answer`, `/api/lobby/{id}/game/bet` |
| все остальные | требуют аутентификации (`anyRequest().authenticated()`) |

Важно: `permitAll` для гостевых маршрутов не означает анонимный доступ к данным — сервис всё равно проверяет `X-Player-Token` (и вернёт 401 при отсутствии/недействительности токена). `POST /api/sessions/join` в список `permitAll` не входит: вход по аккаунту требует JWT. Проверка этого разделения покрыта `JeopardyGuestSecurityTest`.

## 6.3. Группы эндпоинтов

Ниже перечислены все контроллеры (`AuthController`, `ProfileController`, `UserController`, `DeckController`, `DeckCategoryController`, `CardController`, `GameController`, `LobbyController`, `PlayController`, `ImageController`, `GameImageController`, `MarketVideoController`). Для игровых режимов детали фаз и расчётов — в [04-live-games.md](./04-live-games.md).

### 6.3.1. Аутентификация (`/api/auth`)

| Метод | Путь | Доступ | Запрос | Ответ | Ограничения |
|---|---|---|---|---|---|
| POST | `/api/auth/register` | публичный | `{ email, username, password }` | `201 { status: "OK" }` | валидация DTO; дубль email → 409 (в т.ч. после гонки по SQLState `23505`); пароль хешируется только после проверки существования email; токен не выдаётся; rate limit отсутствует |
| POST | `/api/auth/login` | публичный | `{ email, password }` | `200 { accessToken, tokenType: "Bearer", refreshToken }` | `AuthenticationManager`/`DaoAuthenticationProvider`; неверные данные → 401; создаёт refresh-запись в новой семье; rate limit отсутствует |
| POST | `/api/auth/refresh` | публичный | `{ refreshToken: NotBlank }` | `200 LoginResponse` с новым access и ротированным refresh | 401 для неизвестного/истёкшего/отозванного/повторного токена; повторный токен отзывает всю семью |
| POST | `/api/auth/logout` | публичный (тело необязательно) | `{ refreshToken? }` (без `@Valid` и `@NotBlank`) | `204` | отзывает семью переданного токена; без/с неизвестным токеном — безопасный no-op |

### 6.3.2. Пользователь и профиль (`/api/users/me`)

| Метод | Путь | Доступ | Запрос | Ответ | Ограничения |
|---|---|---|---|---|---|
| GET | `/api/users/me` | `Bearer` | — | `UserResponse { id, username, email, role, description }`, `Cache-Control: no-store` | пользователь определяется по `uid` из JWT (`CurrentUserService`) |
| PATCH | `/api/users/me` | `Bearer` | `UpdateProfileRequest`: `email?`, `password?`, `username?`, `description?`, `currentPassword?` | `UserResponse` | ручная валидация (`email` ≤254 и `@Email`, `username` ≤100, `description` ≤2000, `password` 8..72); смена email/пароля требует верного `currentPassword`; занятый email → 409; после смены пароля отзываются все refresh-токены; старый access-JWT продолжает работать по `uid`; поля паролей очищаются в `finally` |
| DELETE | `/api/users/me` | `Bearer` | — | `204` | удаляет пользователя; в PostgreSQL каскадом удаляются его `refresh_tokens`, `events` (и через них версии/сессии/игровые данные); в MongoDB предварительно удаляются его колоды, карточки и категории; файлы в Garage не очищаются |

### 6.3.3. Колоды (`/api/decks`)

| Метод | Путь | Доступ | Запрос | Ответ | Ограничения |
|---|---|---|---|---|---|
| POST | `/api/decks` | `Bearer` | `CreateDeckRequest { title ≤200 NotBlank, description ≤2000?, isPublic, type?: NORMAL/QUIZ/JEOPARDY }` | `201 Deck` | по умолчанию `type=NORMAL`; владелец = текущий пользователь; инвалидация кэша recent decks |
| GET | `/api/decks` | `Bearer` | `Pageable` (`page`, `size`, `sort`) | `Page<Deck>` — только свои | для точной страницы `RecentDecksCache.PAGE` используется Redis-кэш с fallback на MongoDB |
| GET | `/api/decks/{deckId}` | `Bearer` | — | `Deck` | владелец или любой аутентифицированный для `isPublic=true`; иначе 403; нет колоды → 404 |
| PUT | `/api/decks/{deckId}` | `Bearer` | `UpdateDeckRequest { title, description?, isPublic }` | `Deck` | только владелец (403); `title` NotBlank ≤200, `description` ≤2000; `updatedAt` обновляется |
| PATCH | `/api/decks/{deckId}/title` | `Bearer` | `{ title }` | `Deck` | только владелец; `title` NotBlank ≤200 |
| PATCH | `/api/decks/{deckId}/game-mode` | `Bearer` | `{ title, type }` | `Deck` | только владелец; `NORMAL` нельзя установить и нельзя сменить режим у `NORMAL` (409); карточки не переписываются |
| DELETE | `/api/decks/{deckId}` | `Bearer` | — | `204` | только владелец; удаляет карточки и категории колоды в MongoDB; опубликованные версии мероприятий не затрагиваются |

Ответ `Deck` содержит `id`, `ownerId`, `title`, `type`, `description`, `isPublic`, `createdAt`, `updatedAt`, `categoryOrder?`.

### 6.3.4. Категории коллекций (`/api/decks/{deckId}/categories`)

Предназначены для коллекций типа `JEOPARDY` («Своя игра»).

| Метод | Путь | Доступ | Запрос | Ответ | Ограничения |
|---|---|---|---|---|---|
| GET | `/api/decks/{deckId}/categories` | `Bearer` | — | `DeckCategory[]` | доступ на чтение (`getDeckForRead`); порядок по `categoryOrder` колоды, иначе по `position,id` |
| POST | `/api/decks/{deckId}/categories` | `Bearer` | `{ title ≤200 NotBlank }` | `DeckCategory` | только владелец; колода должна быть `JEOPARDY` (иначе 409); `position = max+1`; блокировка контента `DeckContentLock`, отметка редактирования |
| PUT | `/api/decks/{deckId}/categories/{id}` | `Bearer` | `{ title }` | `DeckCategory` | только владелец; категория должна принадлежать колоде (иначе 404); `title` NotBlank ≤200 |
| PUT | `/api/decks/{deckId}/categories/order` | `Bearer` | `{ ids: string[] }` | `DeckCategory[]` в новом порядке | только владелец; список должен содержать ровно все текущие id без дублей, иначе 409; порядок сохраняется одним `$set categoryOrder` в документе колоды |
| DELETE | `/api/decks/{deckId}/categories/{id}` | `Bearer` | — | `204` | только владелец; если в категории есть карточки → 409 «Сначала переместите карточки из категории» |

### 6.3.5. Карточки (`/api/decks/{deckId}/cards`)

| Метод | Путь | Доступ | Запрос | Ответ | Ограничения |
|---|---|---|---|---|---|
| POST | `/api/decks/{deckId}/cards` | `Bearer` | `Card` | `201 Card` | только владелец; `id` и `deckId` назначает сервер; `categoryId`, если задан, должен принадлежать колоде; `points` 1..1 000 000, `answerRule` ∈ `ANY|ALL`, `imageId` — UUID-строка; `depth` 0..64; лимит 1000 карточек не enforced |
| POST | `/api/decks/{deckId}/cards/batch` | `Bearer` | `{ cards: Card[1..100] }` | `201 Card[]` | только владелец; всем карточкам назначаются новые id; пустой список или >100 → 400 |
| GET | `/api/decks/{deckId}/cards` | `Bearer` | — | `Card[]` | чтение колоды (владелец или публичная); сортировка по `position` (nulls last) |
| GET | `/api/decks/{deckId}/cards/{cardId}` | `Bearer` | — | `Card` | чтение колоды; карточка из другой колоды или отсутствующая → 404 |
| PUT | `/api/decks/{deckId}/cards/{cardId}` | `Bearer` | `Card` | `Card` | только владелец; заменяет `front`/`back`; `imageId` меняется только если поле присутствовало (старые клиенты не затирают); `quizOptions/correctOption` меняются при наличии `quizOptions`; `correctOptions`/`answerRule` не затираются старыми клиентами; `categoryId` проверяется при наличии; `position`/`depth` сохраняются при отсутствии |
| DELETE | `/api/decks/{deckId}/cards/{cardId}` | `Bearer` | — | `204` | только владелец; повторное удаление → 404 |

Примечание: `PUT` карточки сохраняет `front`/`back` из тела; если старый клиент не прислал одно из этих полей, оно перезапишется `null` (в отличие от необязательных полей квиза/позиции/глубины).

### 6.3.6. Мероприятия и черновики (`/api/events`)

| Метод | Путь | Доступ | Запрос | Ответ | Ограничения |
|---|---|---|---|---|---|
| GET | `/api/events` | `Bearer` | — | `Draft[]` | только свои мероприятия; сортировка по `updated_at DESC, id`, этапы по позиции |
| GET | `/api/events/{id}` | `Bearer` | — | `Draft` | только владелец; иначе 404 «Мероприятие не найдено» |
| PUT | `/api/events/{id}` | `Bearer` | `GameModels.SaveRequest` | `Draft` | `id` задаёт клиент (UUID в пути). `revision=0` создаёт мероприятие; повтор с тем же `id` и идентичным содержимым идемпотентно возвращает существующий черновик с `revision=1`, иначе 409 «Идентификатор мероприятия уже занят». При `revision>0` строка блокируется `FOR UPDATE`, ревизия должна совпасть, иначе 409 «Черновик уже изменён…»; после обновления `revision+1` |
| POST | `/api/events/{id}/publish` | `Bearer` | `{ revision: >0 }` | `Draft` | только владелец; ревизия должна совпасть; если `publishedRevision == revision`, повтор возвращает черновик без создания новой версии; иначе проверяет этапы и копирует контент из MongoDB в неизменяемую версию `event_version_*`, обновляет `published_version_id/published_revision`; пустой список этапов/ошибки контента → 409 и откат транзакции |
| DELETE | `/api/events/{id}` | `Bearer` | — | `204` | только владелец (`DELETE ... WHERE id=? AND owner_id=?`); каскадом удаляются версии, сессии и игровые данные; отсутствующее/чужое → 404 |

`SaveRequest`: `title` NotBlank ≤200, `revision ≥0`, `stages` `@NotNull` (элементы `@Valid`), `initialBalance?` 0..1 000 000, `transition? { enabled, delay 3..120 }`, `dynamicBalance? { enabled, leaderPenalties[3] 0..100, trailingBonuses[3] 0..100, reductionEnabled, leadThresholdPercent? 0..1e9, reductionFaces 1..6 }`. Если `reductionEnabled=true`, а `leadThresholdPercent` не задан → 409. `Draft` дополнительно содержит `publishedVersionId`, `publishedRevision`, `initialBalance`, `transition`, `dynamicBalance`.

Типы этапов и их настройки (`GameModels.Stage`):

- `QUIZ`: `deckId` коллекции викторины; `quiz { seconds 1..3600 (default 30), points 0..1e6, speedBonus 0..1e6, wrongPenalty 0..1e6 }`.
- `MARKET`: `market { question ≤500, outcomeA/B ≤200, seconds 1..3600, minBet 0..1e6, maxBet 0..1e6 (≥minBet), allowChange, showPool, noWinners ∈ NONE|RETURN|REWARD|PENALTY + amount, noBets ∈ NONE|REWARD|PENALTY + amount, imageId?, presetOutcome? 0|1, videoId? }`; `videoId` допускается только при заданном `presetOutcome`, видео должно принадлежать мероприятию (`market_video_assets`).
- `JEOPARDY`: `jeopardy { categories[...] с уникальными id категорий и cardId в ценах; секунды; wrongPenalty; answerMode MANUAL|CHOICE; manualBonusPercent 100..1000; selectionMode HOST|VOTE|ROUND_ROBIN; voteCloseMode ALL|HOST }`; на публикации категории могут собираться из коллекции типа `JEOPARDY` (тогда у cardId должны быть категории) либо из явных цен.
- `AUCTION`: `auction { seconds 1..3600, minimumStep 1..1e6, extensionSeconds 0..3600, closeMode TIMED|HOST, stepType LINEAR|EXPONENTIAL, disputeMethod HIGHEST_BID, noBidAction SKIP, lots[≤100] { id, title ≤200, description ≤5000, reward ≤2000, startPrice 0..1e9, imageId? } }`; на публикации требуется ≥1 лот с непустыми названием и наградой.
- `ROULETTE`: `roulette { seconds 1..3600, minBet 1..1e6, maxBet 1..1e6 ≥minBet, weights[37] 0..1e6 с суммой >0, multipliers[5] (NUMBER, RED, BLACK, EVEN, ODD) 0..1000, до 2 знаков }`.
- `CASE`: `caseSettings { launchMode AUTO|HOST, sectors[1..50] { id, title ≤200 NotBlank, weight 0..1e6, kind POINTS|PERCENT; для POINTS amount ±1e9 и min/maxPercent=null; для PERCENT amount=null, minPercent ∈ -100..1000, maxPercent ≥minPercent } }`; сумма весов >0; уникальные id секторов.

### 6.3.7. Лобби и сессии (`/api/events/{eventId}/sessions`, `/api/sessions/**`, `/api/lobby/**`)

Типы ответов (`LobbyModels`): `HostSession { id, code, inviteId, players: [{id,name,avatar}], status }`, `ActiveSession { id, title, code, playerCount }`, `GuestSession { id, players, status }`, `JoinResult { session: GuestSession, playerId, token }`. Статусы: `LOBBY`, `RUNNING`, `FINISHED`, `CLOSED`, `EXPIRED`, `KICKED`.

| Метод | Путь | Доступ | Запрос | Ответ | Ограничения и особенности |
|---|---|---|---|---|---|
| POST | `/api/events/{eventId}/sessions?replaceExisting=false` | `Bearer`, владелец мероприятия | query `replaceExisting` (default `false`) | `HostSession` | ведущий может иметь только одну активную (`LOBBY`/`RUNNING`) сессию на аккаунт: если активна сессия того же мероприятия — возвращается она; если другого и `replaceExisting=false` → 409; при `true` старые закрываются в той же транзакции. Сначала публикует свежую версию (`publishFresh`), затем создаёт сессию с кодом `000000..999999` (до 32 попыток при коллизии кода), `inviteId=UUID`, `expires_at=+2h`, копирует настройки автоперехода из версии. Ошибка публикации откатывает всё |
| GET | `/api/sessions/{id}` | `Bearer`, владелец | — | `HostSession` | только владелец; статус `LOBBY` с истёкшим `expires_at` отображается как `EXPIRED` |
| GET | `/api/sessions/active` | `Bearer` | — | `ActiveSession[]` | только свои: `RUNNING` или неистёкшие `LOBBY`, по `created_at DESC` |
| POST | `/api/sessions/{id}/close` | `Bearer`, владелец | — | `HostSession` | `RUNNING` или активное `LOBBY` → `CLOSED`; истёкшее `LOBBY` → `EXPIRED`; повтор для уже закрытых статусов — без изменений |
| POST | `/api/sessions/{id}/players/{playerId}/kick` | `Bearer`, владелец | — | `HostSession` | только пока лобби в статусе `LOBBY` (иначе 409); проставляет `kicked_at`; отсутствующий игрок → 404 |
| POST | `/api/lobby/join` | публичный + `X-Join-Request-Id`, `X-Join-Request-Secret` | `JoinRequest { code, name, inviteId?, avatar? }` | `JoinResult` | валидация DTO, затем лимит `LobbyJoinLimiter` в контроллере (до входа в сервис); повтор с тем же `requestId`+`secret` возвращает ту же посадку и токен; другое имя → 409; kicked/left → 410; мест всего 30, занятость места проверяется под блокировкой комнаты; игрок с повторным `requestId` получает исходное место даже при заполненном лобби |
| POST | `/api/sessions/join` | `Bearer` (аккаунт) + `X-Join-Request-Id`, `X-Join-Request-Secret` | `AccountJoinRequest { code, inviteId?, avatar? }` | `JoinResult` | лимит `LobbyJoinLimiter`; имя из профиля; повторный вход аккаунта возвращает/обновляет его запись (без дубля); `join_request_id`, уже занятый другим `userId`, → 409; покинувший/удалённый игрок может вернуться только в `LOBBY`, иначе 410; новый аккаунт в `RUNNING` → 404 |
| GET | `/api/lobby/{id}` | публичный + `X-Player-Token` | — | `GuestSession` | kicked → `KICKED` с пустым `players`; `CLOSED` → пустой `players`; `EXPIRED` → 410; неверный токен → 401; активные игроки сортируются по `seat` |
| POST | `/api/lobby/{id}/leave` | публичный + `X-Player-Token` | — | `204` | блокирует строку сессии, проставляет `left_at` (идемпотентно); неверный токен → 401 |

### 6.3.8. Управление игрой ведущим (`/api/sessions/{id}/game`, `/api/sessions/{id}`)

Все маршруты требуют `Bearer` владельца; не-владелец получает 404. Игровые DTO и фазы подробно описаны в [04-live-games.md](./04-live-games.md).

| Метод | Путь | Запрос | Ответ | Назначение и ограничения |
|---|---|---|---|---|
| POST | `/api/sessions/{id}/game/start` | — | `View` | переводит `LOBBY` → `RUNNING`: требует неистёкшее лобби и хотя бы одного активного игрока, начисляет каждому `INITIAL` (идемпотентно `ON CONFLICT DO NOTHING`), открывает первый раунд; повтор при `RUNNING`/`FINISHED` возвращает текущий `View` |
| GET | `/api/sessions/{id}/game` | — | `View` | `hostView`; при необходимости досчитывает просроченный раунд; если игра `RUNNING` и есть просрочка — берёт блокировку сессии; обычное чтение идёт в read-only транзакции `REPEATABLE READ` |
| POST | `/api/sessions/{id}/game/next` | `{ roundId }` | `View` | следующий раунд/этап; если `roundId` не текущий или сессия `FINISHED` — возвращает текущее состояние (повтор безопасен); требует `phase=RESULT`, иначе 409; после последнего этапа переводит сессию в `FINISHED` |
| POST | `/api/sessions/{id}/game/close-round` | `{ roundId }` | `View` | принудительное закрытие текущего раунда (ведущим): если `roundId` не текущий — возвращает `View`; для этапа `AUCTION` запрещено (409 «Завершите торги в панели аукциона»); форсирует расчёт `settleDue(id, true)` |
| POST | `/api/sessions/{id}/game/resolve` | `{ roundId, option }` (`@Min(0)`; сервис принимает только 0/1, иначе 409) | `View` | рынок: зафиксировать исход, когда фаза `AWAIT_RESULT`; если раунд сменился — возвращает `View`; если `phase=RESULT` и исход совпадает — `View`, иначе 409; при заданном `presetOutcome` — 409 (нужен `reveal-preset`); если текущий этап не `MARKET` — 409 |
| POST | `/api/sessions/{id}/game/reveal-preset` | `{ roundId }` | `View` | рынок с заранее заданным исходом: раунд должен совпадать и быть `MARKET`, исход задан, фаза `AWAIT_RESULT`; если у рынка есть видео — 409 (сначала видео/`finished`/`skip`); если `RESULT` — возвращает `View` |
| POST | `/api/sessions/{id}/game/market/video/start` | `{ roundId }` | `View` | запускает раскрытие видео: только для текущего `MARKET` в `AWAIT_RESULT`, при наличии `videoId` и `presetOutcome`; вставляет `game_market_reveals(round_id)` (`ON CONFLICT DO NOTHING`); повтор при `RESULT` возвращает `View` |
| POST | `/api/sessions/{id}/game/market/video/finished` | `{ roundId }` | `View` | завершение видео: требует, чтобы прошло не менее `duration_ms - 1s` с `started_at` (иначе 409 «Видео ещё не завершено»), фиксирует исход `presetOutcome`; повтор при `RESULT` возвращает `View` |
| POST | `/api/sessions/{id}/game/market/video/skip` | `{ roundId }` | `View` | то же, но без проверки времени; требует `presetOutcome` и `videoId`; фиксирует исход |
| GET | `/api/sessions/{id}/game/jeopardy` | — | `JeopardyState` | `jeopardyHost`: доска с категориями/вопросами/очками, ответ и правильный вариант видны в `RESULT` (а также ведущему в `OPEN`/`AWAIT_RESULT`), `canAnswer=false`, есть счётчики голосов |
| POST | `/api/sessions/{id}/game/jeopardy/select` | `{ roundId, questionId }` | `View` | выбор вопроса ведущим (только `selectionMode=HOST`, иначе 409); повтор того же вопроса возвращает `View`; уже сыгранный вопрос → 409; ставит `PREPARING` на 6 секунд, фиксирует снапшот рейтинга |
| POST | `/api/sessions/{id}/game/jeopardy/close-vote` | `{ roundId }` | `View` | ведущий закрывает голосование (`selectionMode=VOTE`, фаза `BOARD`); победитель — вопрос с максимумом голосов активных игроков, при равенстве используется `random()`; без голосов → 409 |
| POST | `/api/sessions/{id}/game/jeopardy/judge` | `{ roundId, correct, respondentId? }` | `View` | оценка ведущего: если `phase=RESULT` и оценка совпадает — `View`, иначе 409; допустимо в `OPEN`/`AWAIT_RESULT`; если ответивший (`respondent`) отсутствует, `correct=true` или фаза не `AWAIT_RESULT` → 409; при `respondentId` и варианте `CHOICE` проверка отклоняется (409); неверный ответ передаёт очередь следующему нажавшему |
| GET | `/api/sessions/{id}/game/auction` | — | `AuctionState` | ведущий видит полный список принятых ставок (`bids`), лидера, лот, `minimumBid`, `deadline` (null для `HOST`), победителя в `RESULT` |
| POST | `/api/sessions/{id}/game/auction/close` | `{ roundId }` | `AuctionState` | досрочное закрытие торгов ведущим (для `HOST` — единственный способ завершить, для `TIMED` — досрочно): только `RUNNING`, текущий раунд `AUCTION`, фаза `OPEN`; если `RESULT` — возвращает состояние; победитель — высшая ставка активного игрока, списывается `AUCTION`-запись; при нехватке баланса победителя → 409 |
| GET | `/api/sessions/{id}/game/case` | — | `CaseState` | `caseHost`: все сектора и (в `RESULT`) результаты всех игроков (`results`), `myResult=null` |
| POST | `/api/sessions/{id}/game/case/spin` | `{ roundId }` | `CaseState` | запуск кейса в режиме `launchMode=HOST`: только текущий `CASE`, фаза `AWAIT_RESULT`; в `AUTO` → 409; повтор в `RESULT` возвращает состояние; бросок сохраняется один раз на игрока |
| GET | `/api/sessions/{id}/game/roulette` | — | `RouletteState` | `rouletteHost`: лимиты ставок, результат (только когда сохранён в `round.result`), пустой список личных ставок (`bets=[]`), `availableBalance=null` |
| GET | `/api/sessions/{id}/auto-advance` | — | `AutoAdvance { seconds?: int|null, delay: int }` | только владелец; текущие настройки автоперехода |
| PUT | `/api/sessions/{id}/auto-advance` | `AutoAdvanceRequest { seconds?: 3..120, delay?: 3..120 }` | `AutoAdvance` | только владелец; запрещено для `CLOSED/FINISHED/EXPIRED`; если переданы оба и они различаются → 409; `seconds=null` выключает автопереход; при включении сбрасывает `result_at` текущего `RESULT`-раунда, давая ведущему полный интервал на отмену |
| GET | `/api/sessions/{id}/game/adjustments` | — | `Adjustment[]` | журнал ручных корректировок сессии (только владелец) |
| POST | `/api/sessions/{id}/game/adjustments` | `AdjustmentRequest { commandId, playerId, amount, reason }` | `View` | ручная корректировка: только `RUNNING`, игрок из сессии, сумма ≠ 0 и в пределах ±1 000 000 000, причина непустая ≤500 символов; нельзя опустить баланс ниже зарезервированных ставок и превысить `Long.MAX` с учётом возможной выплаты рулетки; запись в `game_manual_adjustments` и `game_score_entries(kind=MANUAL)`; повтор с тем же `commandId` и теми же полями возвращает `View`, с другими — 409; конкурентные повторы применяются один раз |

### 6.3.9. Игровые команды игрока (`/api/lobby/{id}/game...`)

Все маршруты публичные на уровне Spring Security, но требуют `X-Player-Token`; недействительный/чужой/просроченный токен → 401, закрытая/истёкшая сессия → 410/409 по правилам конкретного режима.

| Метод | Путь | Запрос | Ответ | Назначение и ограничения |
|---|---|---|---|---|
| GET | `/api/lobby/{id}/game` | — | `View` | `guestView`: role-aware снимок; для `CLOSED`/`EXPIRED` → 410; `FINISHED` отдаётся `View` с итогами; для активной игры — вопрос/варианты/личный ответ/баланс без чужих секретов |
| POST | `/api/lobby/{id}/game/answer` | `AnswerChoice`: `{ roundId, option? }` или `{ roundId, options? }` | `View` | квиз: ровно одно из `option`/`options`; `options` 1..100 неотрицательных; нормализация — сортировка и уникальность (дубли → 409); вариант должен существовать; `ANY` требует ровно один выбор, `ALL` — точное совпадение множества верных; повтор с тем же выбором возвращает `View`, с другим — 409; принимается только в `OPEN` до `deadline`, иначе 409 |
| POST | `/api/lobby/{id}/game/bet` | `{ roundId, outcome: 0|1, amount ≥0, expectedRevision ≥0 }` | `View` | рынок: `amount > 0` должен быть ≥ `minBet`; сумма ставок на оба исхода не может превышать баланс; при совпадении суммы с текущей ставкой возвращает `View` без изменения; при несовпадении `expectedRevision` с сохранённой ревизией → 409; изменение ставки допустимо только при `allowChange` и только в фазе `OPEN` до дедлайна; `ON CONFLICT ... DO UPDATE` инкрементирует `revision` |
| GET | `/api/lobby/{id}/game/jeopardy` | — | `JeopardyState` | гость видит доску, кто отвечает, счётчики голосов, свой голос; ответ/правильный вариант — только в `RESULT`; `canSelect` учитывает режим выбора |
| POST | `/api/lobby/{id}/game/jeopardy/select` | `{ roundId, questionId }` | `View` | выбор вопроса игроком: в `ROUND_ROBIN` — только очередным игроком (по кругу мест), в `VOTE` — записывает голос (`ON CONFLICT DO NOTHING`), повтор того же голоса идемпотентен, отличный → 409; если все активные проголосовали и `voteCloseMode=ALL`, вопрос выбирается автоматически; в `HOST` → 409; повтор после смены фазы возвращает `View`, если это был его голос/выбор |
| POST | `/api/lobby/{id}/game/jeopardy/ready` | `{ roundId }` | `Receipt { roundId, playerId, position, receivedAt }` | нажатие «Готов»: блокирует сессию, проверяет токен; повтор возвращает прежний `Receipt` даже после закрытия раунда; новый приём только в `RUNNING`, фаза текущего раунда `OPEN` и `deadline > now`, иначе 409; позиция = число уже нажавших + 1 |
| POST | `/api/lobby/{id}/game/jeopardy/answer` | `AnswerChoice` | `View` | ответ игрока в режиме `CHOICE`: только текущий отвечающий (первый нажавший без ответа); повтор с тем же выбором возвращает `View`, иной — 409; сохраняется один ответ на игрока/раунд; после ответа начисление/списание и передача очереди при неверном ответе |
| GET | `/api/lobby/{id}/game/auction` | — | `AuctionState` | гость видит лот, текущую высшую ставку/лидера, `minimumBid`, свой `myBid` и `balance`, победителя в `RESULT`; список `bids` пуст (`viewer != null → List.of()`) |
| POST | `/api/lobby/{id}/game/auction/bid` | `{ roundId, commandId, amount ≥0 }` | `AuctionState` | `commandId` — первичный ключ ставки; повтор с теми же `session/round/player/amount` возвращает состояние, любой конфликт параметров → 409; требуется `RUNNING`, текущий раунд `AUCTION`, фаза `OPEN`, для `TIMED` — до `deadline`; `amount ≥ minimumBid` и `≤ balance`; ставка в последнем окне `extensionSeconds` продлевает дедлайн (для `TIMED`); резервируется только лучшая ставка игрока |
| GET | `/api/lobby/{id}/game/roulette` | — | `RouletteState` | гость видит лимиты, свой свободный баланс (`balance - sum(свои ставки)` до результата), свои ставки и (в `RESULT`) свой `change` и выпавшее число |
| POST | `/api/lobby/{id}/game/roulette/bet` | `{ roundId, commandId, kind, number?, amount 1..1e6 }` | `RouletteState` | `kind` ∈ `NUMBER|RED|BLACK|EVEN|ODD`; для `NUMBER` нужен `number 0..36`, иначе `number` должен быть null; `commandId` — pk ставки, повтор с теми же параметрами идемпотентен, конфликт → 409; только `OPEN` до дедлайна; `amount ≥ minBet`; не более 100 ставок игрока за раунд; `amount ≤ balance - reserved`; сумма возможных выплат с балансом не должна превышать `Long.MAX` |
| GET | `/api/lobby/{id}/game/case` | — | `CaseState` | гость видит сектора/веса и только свой результат (`myResult`), в `RESULT`; чужие результаты не отдаются |

### 6.3.10. Медиа: загрузка, изображения, потоки

| Метод | Путь | Доступ | Запрос/ответ | Ограничения |
|---|---|---|---|---|
| POST | `/api/decks/{deckId}/images` | `Bearer`, владелец колоды (`getDeckForWrite`) | multipart `file` → `{ id }` | `ImageStorage`: непустой файл ≤10 МиБ, JPEG/PNG по содержимому (ImageIO), ≤20 Мп, перекодирование в WebP (`cwebp -q 82`, таймаут 30 с); ключ `decks/{deckId}/{imageId}.webp` |
| GET | `/api/decks/{deckId}/images/{imageId}` | `Bearer`, чтение колоды (владелец или публичная) | — → `image/webp` | `Cache-Control: no-store`, `X-Content-Type-Options: nosniff` |
| POST | `/api/events/{eventId}/images` | `Bearer`, владелец мероприятия (`games.get`) | multipart `file` → `{ id }` | те же ограничения `ImageStorage`; ключ `events/{eventId}/{imageId}.webp` |
| GET | `/api/events/{eventId}/images/{imageId}` | `Bearer`, владелец мероприятия | — → `image/webp` | те же заголовки |
| GET | `/api/sessions/{id}/game/images/{imageId}` | `Bearer`, владелец игры | — → `image/webp` | `PlayService.hostImage`: отдаёт только изображение, относящееся к **текущему** раунду и разрешённое его фазой (`PlayService.currentImage`): лот аукциона в своей фазе; вопрос/ответ — только в `RESULT`; рынок — изображение этапа; для `JEOPARDY` в фазе `BOARD` — ничего; закрытая/завершённая сессия — 404 |
| GET | `/api/lobby/{id}/game/images/{imageId}` | публичный + `X-Player-Token` | — → `image/webp` | `PlayService.guestImage`: те же правила текущего раунда + проверка токена; закрытая/истёкшая сессия → 410 |
| POST | `/api/events/{eventId}/market-videos` | `Bearer`, владелец мероприятия (`games.get`) | multipart `file` → `{ id }` | `MarketVideoStorage`: ≤50 МиБ, пустой файл отклоняется; проверка сигнатуры `ftyp` в MP4; `ffprobe` с `-protocol_whitelist file,pipe`, ищет видеопоток `h264`, длительность 1..300 с (таймаут 15 с); запись в `market_video_assets(id,event_id,duration_ms,size_bytes)`; ключ `events/{eventId}/videos/{id}.mp4` |
| GET | `/api/sessions/{id}/game/market/videos/{videoId}` | `Bearer`, владелец игры | — → `video/mp4` поток | `PlayService.marketVideo`: сессия `RUNNING`, текущий раунд `MARKET` в `AWAIT_RESULT`, `videoId` совпадает с видео этапа, есть `game_market_reveals` (видео запущено ведущим), нет более нового раунда; `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `Content-Length`; отдельного гостевого маршрута для потока видео нет — презентация и ведущий используют хозяйственный `Bearer`-маршрут |

Ограничения загрузок на уровне Spring: `spring.servlet.multipart.max-file-size=50MB`, `max-request-size=51MB` (`application.properties`). Превышение лимита multipart обрабатывается Spring до контроллера (не `ErrorResponse`). Ошибки валидации `ImageStorage`/`MarketVideoStorage` — `IllegalArgumentException` → 409; занятость семафора (2 одновременные обработки для изображений, 2 для видео) — `ResponseStatusException 429`. Для работы нужны бинарники `cwebp` (пакет `libwebp-tools`) и `ffprobe` (`ffmpeg`) в PATH; в Docker-образе они установлены (`Dockerfile`). Отсутствие ключей Garage (`GARAGE_ACCESS_KEY`/`GARAGE_SECRET_KEY`) приводит к `IllegalStateException`/500 при обращении к хранилищу.

### 6.3.11. Сводная карта путей

```mermaid
flowchart LR
  subgraph Public["Публичные (с проверкой токена игрока)"]
    LobbyJoin["POST /api/lobby/join"]
    LobbyGet["GET /api/lobby/{id}"]
    LobbyLeave["POST /api/lobby/{id}/leave"]
    LobbyGame["GET/POST /api/lobby/{id}/game/**"]
  end
  subgraph PublicAuth["Публичные без JWT"]
    Register["POST /api/auth/register"]
    Login["POST /api/auth/login"]
    Refresh["POST /api/auth/refresh"]
    Logout["POST /api/auth/logout"]
  end
  subgraph Account["Требуют Bearer JWT"]
    Me["/api/users/me"]
    Decks["/api/decks/**"]
    Events["/api/events/**"]
    Host["/api/sessions/** (владелец)"]
    JoinAccount["POST /api/sessions/join"]
    Media["/api/decks/{id}/images, /api/events/{id}/images|market-videos"]
  end
```

## 6.4. Идемпотентность, повторы и гонки

Сервер авторитетен: время, порядок, случайность, исходы и баланс определяет сервер; клиент передаёт только идентификаторы команд и параметры действия.

### Механизмы по операциям

| Операция | Ключ/механизм идемпотентности | Поведение при повторе | Конфликт |
|---|---|---|---|
| Регистрация | уникальность `users.email` + проверка SQLState `23505` | — | 409 «Этот адрес уже зарегистрирован» (в т.ч. при гонке) |
| Refresh | строка `refresh_tokens ... FOR UPDATE`, ротация с `replaced_by` | повтор старого токена → 401 и отзыв всей семьи | — |
| Вход в лобби (гость/аккаунт) | `X-Join-Request-Id` + `X-Join-Request-Secret` (HMAC), уникальность `(session_id, join_request_id)` и `(session_id, token_hash)`, блокировка сессии `FOR UPDATE` | тот же `playerId` и токен (в т.ч. после старта игры) | другое имя/другой userId/другое тело на тот же `requestId` → 409; kicked/left → 410 |
| Открытие лобби | блокировки `users ... FOR UPDATE`, `events ... FOR UPDATE`, уникальный частичный индекс `game_sessions_open_version_idx` на `event_version_id` для `LOBBY`; одна активная сессия на владельца проверяется под блокировкой пользователя | если активна та же игра — возвращает существующую сессию; `publishFresh` создаёт новую версию при новом открытии | другая активная игра без `replaceExisting` → 409; не удалось выделить код → 503 |
| Сохранение черновика | `events.revision` + `SELECT ... FOR UPDATE` (`lockDraft`); при создании `INSERT ... ON CONFLICT (id) DO NOTHING` | `revision=0` с тем же `id` и эквивалентным содержимым возвращает существующий черновик; `revision>0` с истёкшей ревизией → 409 | 409 «Черновик уже изменён…» / «Идентификатор мероприятия уже занят» |
| Публикация | `revision` + `published_revision` | если `publishedRevision == revision` (не `publishFresh`), возвращает черновик без новой версии | несовпадение ревизии → 409; ошибки контента → 409, транзакция откатывается |
| `next`, `close-round`, `resolve`, `reveal-preset` | `roundId` в теле; блокировка сессии (`hostLock`) | если `roundId` уже не текущий — возвращает текущий `View` (для `resolve` также совпадение исхода в `RESULT`); `next` при `FINISHED` — `View` | `close-round` для `AUCTION` → 409; `resolve` при несовпавшем исходе в `RESULT` → 409 |
| Ставка рынка | `expectedRevision` + уникальная строка `game_market_bets(round_id, player_id, outcome)`; `ON CONFLICT DO UPDATE ... revision = revision + 1` | если сумма совпадает с сохранённой — возвращает `View` (в т.ч. со старым `expectedRevision`); если ревизия не совпала — 409 «Ставка изменилась…» | 409 |
| Ставка аукциона | `commandId` = `game_auction_bids.id` (PK), проверка существующей записи до вставки | совпадение `session/round/player/amount` → возвращает `AuctionState`; иначе 409 | 409 «Идентификатор ставки уже использован» |
| Ставка рулетки | `commandId` = `game_roulette_bets.id` (PK), дополнительно `INSERT ... ON CONFLICT (id) DO NOTHING` | совпадение всех полей → `RouletteState`; иначе 409 | 409 |
| Ответ квиза | PK `(round_id, player_id)` в `game_quiz_answers`; повтор читает сохранённый ответ | тот же выбор → `View`; другой выбор → 409 | 409 «Ответ уже принят» |
| «Готов» в «Своей игре» | PK `(round_id, player_id)` в `game_jeopardy_presses`; проверка до вставки | возвращает прежний `Receipt` даже после смены раунда | новый приём после закрытия → 409 |
| Голос/выбор вопроса | PK `(round_id, player_id)` в `game_jeopardy_votes`, `ON CONFLICT DO NOTHING`; `game_jeopardy_selectors` (PK `round_id`) | повтор того же голоса — `View`; после смены фазы — `View`, если голос/выбор был принят | другой голос → 409; не тот режим/очередь → 409 |
| Ответ «Своей игры» (`CHOICE`) | PK `(round_id, player_id)` в `game_jeopardy_answers` | тот же выбор → `View`, другой → 409 | 409 |
| Оценка ведущего | `round.result` в `RESULT` | совпавшая оценка → `View` | другая оценка → 409 |
| Ручная корректировка | `commandId` = `game_manual_adjustments.id` (PK); проверка до вставки под блокировкой сессии | те же `session, player, author, amount, reason` → `View`; иначе 409 | 409 |
| Расчёт раунда/начисления | уникальные частичные индексы `game_score_entries`: `INITIAL (session_id, player_id)`, `QUIZ/MARKET (round_id, player_id, kind)`, `JEOPARDY (round_id, player_id)`, `ROULETTE (round_id, player_id)`, `LEADER_DRAW (round_id)`; вставки `ON CONFLICT DO NOTHING` | повторный расчёт не создаёт вторую запись | защита на уровне БД |
| Исходы раунда | `game_rounds.phase = 'RESULT'` + `result`; повторный вызов видит фазу и не меняет результат | `settleDue`/`settleLocked` идемпотентны в рамках блокировки сессии; `game_case_results` PK `(round_id, player_id)`; `game_market_reveals` PK `round_id` | — |

### Блокировки и транзакции

- Все изменяющие игровые команды проходят через блокировку строки сессии: `PlayRepository.lockRunning`/`hostLock`/`hostSession` (`SELECT ... FOR UPDATE`) либо `LobbyService` (`FOR UPDATE`). Это сериализует команды одной комнаты, не блокируя другие комнаты; `LobbyModesPostgresTest` и `LobbyScoresPostgresTest` покрывают одновременные ставки, ответы, нажатия «Готов» и корректировки.
- Обычные GET-состояния (`hostView`, `guestView`, `rouletteHost`, `caseHost` и т.д.) читают в транзакции `REPEATABLE READ` без ожидания блокировки сессии, если расчёт просрочки не требуется; `needsSettlement` проверяется отдельно. Просроченные раунды досчитываются:
  - при чтении/команде («лениво») через `settleDue`/`settleLocked`;
  - фоновым `PlayDeadlineScheduler` (`@Scheduled(fixedDelay = 1000)`): выбирает до 200 просроченных сессий пачками со смещением, обрабатывает до 50 за проход, для каждой вызывает `PlayService.settleTimed` с `SET LOCAL lock_timeout = '250ms'`, чтобы занятая комната не задерживала остальные; при ошибке сессия пропускается на 30 секунд (`retryAfter`).
- Автопереход `auto_advance_seconds` (для квиза после `RESULT`) также обрабатывается планировщиком и `settleTimed`.
- Рынок резервирует баланс только на уровне проверок при ставке (сумма ставок игрока на оба исхода против баланса); аукцион резервирует только лучшую ставку лидера; рулетка — сумму всех ставок игрока; ручная корректировка не даёт уйти ниже резерва.
- В `GameService.publish` блокировки контента берутся по отсортированным `deckId` через `pg_advisory_xact_lock(hashtextextended(deckId, 674321))`, чтобы публикации с пересекающимися коллекциями не давали взаимоблокировку.

## 6.5. Безопасность

### 6.5.1. Фильтр-цепочка Spring Security

- `SecurityConfig.securityFilterChain`: включён `cors`, `csrf.disable()`, `sessionManagement(STATELESS)`, `formLogin.disable()`, `httpBasic.disable()`, `oauth2ResourceServer().jwt(...)` с `JwtAuthenticationConverter` (claim `role` → authority без префикса). Авторизация запросов — матрица из 6.2.4; всё, что не перечислено в `permitAll`, требует аутентификации.
- `JwtDecoder` — `NimbusJwtDecoder.withSecretKey(key).macAlgorithm(HS256)`; проверяются подпись и срок. Секрет не должен быть короче 32 байт после Base64-декодирования.
- В приложении нет собственных сервлет-фильтров логирования/ограничения запросов (`OncePerRequestFilter` и т.п. отсутствуют); `CurrentUserId` реализован сервисом `CurrentUserService` через `SecurityContextHolder`.
- Роли не используются для авторизации (см. 6.2.1), поэтому `ADMIN` не даёт дополнительных прав и не открывает скрытых маршрутов.

### 6.5.2. CORS

`CorsConfigurationSource` в `SecurityConfig`:

- `allowedOrigins` — список из `app.cors.allowed-origins` (`CORS_ALLOWED_ORIGINS`) через запятую; значение по умолчанию в `application.properties`: `http://localhost:3000,http://127.0.0.1:3000,https://backend-ssnagin.ssngn.ru`. В `docker-compose.yml` для `spring-app` значение по умолчанию расширено: `http://localhost:3000,http://127.0.0.1:3000,http://localhost:3001,http://127.0.0.1:3001,https://backend-ssnagin.ssngn.ru`. Backend-workflow дополнительно гарантирует наличие origin `https://ssnagin.ssngn.ru` в `CORS_ALLOWED_ORIGINS`.
- `allowedMethods`: `GET, POST, PUT, PATCH, DELETE, OPTIONS`.
- `allowedHeaders`: `*` (включая `Authorization`, `Content-Type`, `X-Player-Token`, `X-Join-Request-*`, `tuna-skip-browser-warning`).
- `allowCredentials = true`; `maxAge = 3600` — preflight-ответы кэшируются браузером на час, чтобы не платить `OPTIONS` перед каждой игровой командой.
- CORS применяется ко всем путям (`/**`). В production статический фронт (`https://ssnagin.ssngn.ru`) обращается к API по отдельному origin (`https://backend-ssnagin.ssngn.ru/67-cards`), поэтому origin фронтенда обязан быть в `CORS_ALLOWED_ORIGINS`; при локальной работе через Nuxt-прокси запросы same-origin и CORS не задействуется. При добавлении нового домена (Tuna, production) нужно обновить переменную и пересоздать `spring-app` (см. [07-deployment-and-ops.md](./07-deployment-and-ops.md)).
- Нельзя задавать `*` в `allowedOrigins` при `allowCredentials=true` (такая конфигурация нерабочая для credentialed-запросов); в репозитории wildcard не используется.

### 6.5.3. CSP и заголовки безопасности

- Фронтенд подключает модуль `nuxt-security` (`nuxt.config.ts`): `security.csrf = false` (JWT передаётся вручную в `Authorization`, cookie-аутентификации на API нет), `security.headers.contentSecurityPolicy` переопределяет `img-src: ['self', 'data:', 'blob:']` и `media-src: ['self', 'blob:']` — это нужно для показа приватных изображений и видео через `fetch` → `Blob` → `URL.createObjectURL`. Остальные заголовки и директивы CSP берутся из значений по умолчанию `nuxt-security` (в репозитории они не переопределены). Ограничения: `nuxt-security` действует на dev/Node-сервер Nuxt; в production статика раздаётся Caddy (`deploy/67-cards.caddy`), который в этом файле только выставляет `Cache-Control: no-cache` для SPA-fallback, поэтому фактические заголовки production-фронта зависят от конфигурации Caddy/сервера и требуют проверки.
- Backend не добавляет глобальных заголовков CSP/X-Frame-Options/HSTS: их нет в `SecurityConfig` или отдельном фильтре. На уровне ответов медиа выставляются `X-Content-Type-Options: nosniff` и `Cache-Control: no-store` (`ImageController.response`, `MarketVideoController.stream`); защита от подмены типа — принудительные `image/webp`/`video/mp4`.
- Статика фронта и API разделены: Garage слушает `127.0.0.1:3900` и не публикуется наружу; наружу смотрит reverse proxy (Caddy/Tuna), TLS обеспечивается на прокси.

### 6.5.4. Ограничения загрузок и приватность медиа

- Изображения: размер ≤10 МиБ, только JPEG/PNG (определяется по содержимому через `ImageIO`, а не по расширению/заявленному MIME), размеры ≤20 000 000 пикселей, перекодирование в PNG → `cwebp -q 82` (30 с таймаут), результат WebP в приватный бакет `cards-images`. SVG/GIF и прочие форматы отклоняются. Одновременно обрабатывается не более 2 изображений; при занятости — 429.
- Видео: размер ≤50 МиБ, обязательный сигнатура `ftyp` в MP4-контейнере, проверка `ffprobe` с белым списком протоколов `file,pipe`, наличием потока `codec_name=h264` и длительностью 1..300 с (таймаут 15 с), временные файлы удаляются в `finally`, результат кладётся в `events/{eventId}/videos/{id}.mp4`. Одновременно не более 2 загрузок; при занятости — 429.
- Доступ к медиа проверяется на каждом чтении, а не «по ссылке»: изображения колод — через `AccessService`, изображения мероприятий — через владельца мероприятия, игровые изображения — через токен/владельца и правило текущего раунда/фазы (`PlayService.currentImage`), видео — через владельца и состояние раскрытия раунда. Идентификатор файла без прав ничего не даёт (404/403/401).
- Приватность Garage: S3-ключи есть только у backend (переменные окружения), бакет не раздаётся статикой; фронтенд получает байты только через `/api/...` с авторизацией; `MediaImage.vue`/`MarketRevealVideo.vue` получают blob по `fetch` с `Authorization` (или `X-Player-Token`) и освобождают blob URL при размонтировании.
- Ограничения multipart на уровне контейнера сервлетов: `max-file-size=50MB`, `max-request-size=51MB`; для изображений дополнительный лимит 10 МиБ проверяется в `ImageStorage`.
- Незавершённая очистка: удаление карточки/мероприятия/аккаунта не удаляет файлы из Garage (известное ограничение, см. [10-risks-and-roadmap.md](./10-risks-and-roadmap.md) и [03-data-storage.md](./03-data-storage.md)).

### 6.5.5. Ограничение частоты: что реально есть

- **Единственный лимитер входа** — `LobbyJoinLimiter` (`backend/.../games/engine/LobbyJoinLimiter.java`). Он вызывается в `LobbyController` для `POST /api/lobby/join` и `POST /api/sessions/join` до вызова `LobbyService.join*` (после разбора и валидации DTO). Алгоритм: синхронизированный in-memory счётчик в фиксированном окне 1 минута; лимит **60 запросов в минуту на один `clientAddress`** и **1200 запросов в минуту суммарно**; ключ — `HttpServletRequest.getRemoteAddr()`. При превышении — `LobbyException 429`, `LobbyController` добавляет `Retry-After: 60`. Счётчики сбрасываются при перезапуске и не разделяются между экземплярами backend. При работе через reverse proxy (Nuxt/Tuna/Caddy) `getRemoteAddr()` вернёт адрес прокси, если не настроено доверенных `X-Forwarded-For` (в `application.properties` такой настройки нет), поэтому на практике лимит «на адрес» может стать общим для всех клиентов за прокси — это особенность текущей реализации.
- **Лимита на login/register/refresh нет**: `AuthController`/`AuthService` не используют лимитер. Защита входа ограничивается bcrypt cost 10 и проверкой учётных данных; для production рекомендуется добавить rate limiting и аудит (см. 10-risks). Это проверено по коду: классы лимитеров, кроме `LobbyJoinLimiter`, отсутствуют.
- **Ограничение конкурентных тяжёлых операций**: семафоры на 2 одновременные обработки в `ImageStorage` и `MarketVideoStorage` (при занятости — 429 «Загрузка … занята»), плюс таймауты `cwebp` (30 с) и `ffprobe` (15 с).
- **Игровые действия** не имеют отдельного rate limit по количеству запросов; защита от злоупотреблений — блокировка сессии и проверки состояния/баланса. Нагрузка при поллинге описана в [04-live-games.md](./04-live-games.md) и [10-risks-and-roadmap.md](./10-risks-and-roadmap.md).

### 6.5.6. Защита от раскрытия ответов и чужих данных

Правило: проекция состояния зависит от роли наблюдателя (ведущий/гость/презентация) и фазы раунда; правильный ответ, будущие данные и чужие секреты не попадают в DTO раньше времени.

| Режим / данные | Что скрыто и до какого момента | Где реализовано |
|---|---|---|
| Вопрос квиза до старта | В фазе `PREPARING` `View` не содержит `question` (`blocks`), `options`, ответа; `opensAt`/`deadline` видны для обратного отсчёта | `PlayViewReader.view`, `PlayService.openNext` (6 с подготовки) |
| Правильный ответ квиза | `correctOption`, `correctOptions` — только в `RESULT`; `options` — текст вариантов без признака правильности; свой выбор — только `chosenOption`/`chosenOptions` игрока | `PlayViewReader.view` |
| Вопрос «Своей игры» (устный) | Для игроков `options = []`; `answer`, `correctOption`, `correctOptions` — только в `RESULT` (у ведущего также в `OPEN`/`AWAIT_RESULT` для оценивания); изображение ответа — только в `RESULT` | `PlayViewReader.view` (ветка `JEOPARDY`), `JeopardyViewReader.read`, `QuizQuestion.fromJeopardy` (переносит правильный вариант в текст ответа, не в опции) |
| Доска «Своей игры» / презентация | `jeopardyDisplay` и `jeopardyGuest` используют `host=false`: ответ и правильный вариант только в `RESULT`, `canAnswer=false`; гость видит `myVote`, но не чужие голоса | `JeopardyViewReader` |
| Рынок: исход и пул | `pool`, `marketStats`, `betA/betB`, ревизии чужих ставок не раскрываются гостю, если `showPool=false` (`marketStats=null`); в `View` гостя нет чужих сумм. `presetOutcome` не передаётся значением — только флаг `presetOutcomeEnabled`; `marketVideoId` отдаётся ведущему/презентации после `market/video/start`, гостю — `null`; исход появляется в `correctOption`/`result` только в `RESULT` | `PlayViewReader.view`, `MarketMode`, `PlayController` |
| Видео раскрытия рынка | Поток доступен только владельцу, только в текущем `MARKET`/`AWAIT_RESULT` после `POST .../market/video/start`; до старта и без `presetOutcome` → 404/409; гостю поток не выдаётся | `MarketMode.marketVideo`, `MarketVideoController.stream` |
| Аукцион | Гость получает пустой список `bids` (`viewer != null → List.of()`), видит только текущую высшую ставку/лидера, свой `myBid` и баланс; полный журнал ставок — только у ведущего (`viewer == null`); победитель и цена — в `RESULT` | `AuctionMode.auctionState` |
| Рулетка | До `RESULT` `result=null`, чужие ставки не отдаются (в `RouletteState` только ставки самого игрока); выпавшее число сохраняется сервером и раскрывается анимацией по уже сохранённому значению | `RouletteMode.rouletteState`, `settleRoulette` |
| Кейс | Гость видит только `myResult` (в `RESULT`), `results` (все игроки) — только у ведущего/презентации; результат каждого игрока хранится один раз (`game_case_results` PK) | `CaseMode.caseState` |
| Картинки раунда | `currentImage` отдаёт только изображение текущего раунда согласно фазе; чужие/старые/будущие изображения → 404; `GameImageControllerTest` проверяет, что гость не получает изображение вне текущего раунда | `PlayService.currentImage/requireImage` |
| Чужие колоды и мероприятия | Приватные колоды недоступны другим аккаунтам (403/404), чужие мероприятия и игры — 404; публичные колоды доступны только аутентифицированным | `AccessService`, `GameService`, `PlayRepository` |
| Секреты в ответах | `passwordHash` не сериализуется в `UserResponse`; `refreshToken` возвращается только в `LoginResponse`; `uid`/`role` — в JWT; `X-Join-Request-Secret` никогда не возвращается | `UserResponse`, `AuthService` |

Анимации (рулетка, кейс, кубик лидера) проигрывают уже сохранённый серверный результат и не меняют баланс при повторном показе; это следует из `PlayViewReader`/`RouletteMode`/`CaseMode`/`DynamicBalance` и покрыто `LobbyModesPostgresTest` и `LobbyScoresPostgresTest`.

### 6.5.7. Логи и секреты

- В коде логируются только идентификаторы/технические события: предупреждения обновления `updatedAt`/кэша (`DeckService`, `RecentDecksCache`), ошибка планировщика без параметров запроса, факт создания демо-данных (`DemoData`). Токены, пароли, `Authorization`, `X-Player-Token`, `X-Join-Request-Secret`, refresh-токены и тела запросов в логи приложения не пишутся.
- `UpdateProfileRequest` очищает `char[]` паролей в `finally` и не имеет `toString()`, раскрывающего пароль (проверяется `UpdateProfileRequestTest`). `BcryptSha256PasswordEncoder` не превращает исходный `CharSequence` в `String` и очищает временные буферы. `AuthService.register` не хеширует пароль, если email уже занят.
- Конфигурация: `backend/src/main/resources/application.properties` содержит только плейсхолдеры `${...}`; секреты задаются через `credentials.env`/окружение (не коммитить), `backend/.env` Spring не читает. Не выводить значения `JWT_SECRET`, `POSTGRES_PASSWORD`, `GARAGE_*`, `DEMO_PASSWORD`, refresh-токены и заголовки авторизации в логи, тикеты и документацию. В `credentials.env` лежат реальные секреты — файл в `.gitignore`; production-значения передаются через GitHub Actions secrets.
- Ошибки аутентификации: вход возвращает общее «Неправильный логин или пароль» (не раскрывает, существует ли email); регистрация, наоборот, явно сообщает 409 «Этот адрес уже зарегистрирован» (это осознанное поведение текущего API, но оно позволяет проверять существование email). Код/приглашение лобби при ошибке дают общее 404 «Код или приглашение недействительны». `POST /api/auth/refresh` с недействительным токеном — 401 «Сессия истекла. Войдите снова.».

### 6.5.8. Известные остаточные риски (по коду)

- Access-JWT нельзя отозвать до истечения срока (до 15 минут); `/logout` отзывает только refresh-семью. При утечке access-токена он действует до `exp`.
- Нет rate limiting для `/api/auth/login`, `/api/auth/register`, `/api/auth/refresh`; `LobbyJoinLimiter` действует только на join и хранится в памяти процесса.
- Нет проверки сложности пароля сверх длины 8..72 и нет подтверждения email/сброса пароля; `username` уникален на уровне PostgreSQL и проверяется при регистрации, но смена имени в профиле не преобразует конфликт уникальности в понятную ошибку API; email сравнивается без нормализации регистра.
- `Role.ADMIN` не используется; отдельного административного контура и аудита административных действий нет.
- Токены фронтенда хранятся в cookie, которыми управляет NuxtAuth (`67cards.token`, `67cards.refresh`); в `nuxt.config.ts` заданы `sameSite: 'lax'` и `maxAge`, `secure` выставляется на HTTPS плагином `00.auth-config.ts`, но `httpOnly` в конфигурации не задан. При XSS возможна кража токенов; CSP `nuxt-security` снижает поверхность, но не устраняет риск. CSRF отключён, поскольку API не использует автоматически отправляемые cookie для аутентификации (запросы несут `Authorization` вручную через `credentials: 'omit'`).
- Токен игрока и сохранённые сессии лобби фронтенд хранит в `sessionStorage`/`localStorage` (`67cards:lobby:*`); это удобно для переподключения, но означает зависимость от XSS на том же origin.
- Медиа-файлы не удаляются из Garage при удалении сущностей; отсутствуют квоты на объём/число файлов сверх лимитов одной загрузки.
- В production статический фронт раздаётся Caddy без настроенных в репозитории security-заголовков (CSP/HSTS и т.п. зависят от внешней конфигурации Caddy).
- Публичные колоды доступны любому аутентифицированному аккаунту по `deckId` без rate limit на перебор; `Deck`/`Card` отдаются как есть (внутренние поля вроде `ownerId` не скрываются).

## 6.6. Как фронтенд ходит на backend

### Локально: same-origin через Nuxt-прокси

- `nuxt.config.ts`: `ssr: false`, `app.baseURL: '/67-cards/'`, `devServer.host: '127.0.0.1'`, `port: 3000`; `runtimeConfig.public.apiBase` по умолчанию `''`. `routeRules: { '/api/**': { proxy: 'http://127.0.0.1:16768/api/**' } }` — Nuxt (Nitro) принимает `/api/**` и проксирует в backend, поэтому браузер видит один origin `http://127.0.0.1:3000`.
- Плагин `app/plugins/00.auth-config.ts` (enforce pre) при пустом `apiBase` в браузере подставляет `window.location.origin` (абсолютный origin), чтобы глобальный `$fetch`/NuxtAuth не добавил `app.baseURL` `/67-cards/` к пути и не отправил запрос на `/67-cards/api/...`. Тот же плагин выставляет `config.public.auth.baseURL = apiBase`, имена cookie `67cards.token`/`67cards.refresh` и `secure` на HTTPS.
- В `frontend/test` и `nuxt.config.ts` путь API один — `apiEndpoints.ts`; в компонентах медиа пути строятся вручную (`/api/sessions/.../images/...`, `/api/events/.../market-videos`, `/api/sessions/.../market/videos/...`).

### Клиент `useApi`

`frontend/app/composables/api/useApi.ts`:

- `$fetch.create({ baseURL: config.public.apiBase, credentials: 'omit' })` — cookie на API автоматически не уходят; аутентификация только заголовками.
- Для каждого endpoint определяется `isAuthEndpoint = path.startsWith('/api/auth/')` и `isGuestEndpoint = path.startsWith('/api/lobby/')`. Для auth- и lobby-маршрутов `Authorization` удаляется (даже если передан в options); для остальных при наличии `auth.token.value` подставляется `Authorization` (NuxtAuth-токен в формате `Bearer <JWT>`, см. `formatToken` в `@sidebase/nuxt-auth`).
- Перед защищённым запросом `useAuthSession.shouldRefresh()` проверяет срок access-JWT (буфер 2 минуты) и при необходимости обновляет его. На 401 выполняется один повтор после `refreshSession()`; если refresh не удался — сессия очищается (`auth.signOut`/`clearSession`). `refreshSession()` — single-flight (общий промис), чтобы параллельные запросы не предъявили один и тот же refresh-токен и не вызвали отзыв семьи.
- Плагин `01.auth-refresh.client.ts` заранее обновляет сессию по таймеру (`expiresAt - 2 min`, не чаще 5 с) и при возврате фокуса/видимости вкладки (буфер 5 минут), используя тот же single-flight `refreshSession()`. `useAppAuth.login` дополнительно проверяет `status === 'authenticated'` (то есть успешный `/api/users/me` после входа); `useAppAuth.register` вызывает `signUp` с `preventLoginFlow: true` (регистрация не логинит автоматически).

### Заголовки и токены на фронте

| Сценарий | Заголовок/механизм |
|---|---|
| Обычные защищённые вызовы аккаунта (деки, события, хост-игра, профиль, `/api/sessions/join`) | `Authorization: Bearer <accessToken>` через `useApi` |
| Auth-маршруты (`/api/auth/login|register|refresh|logout`) | без `Authorization`; NuxtAuth сам отправляет тело и получает `LoginResponse`; `refreshToken` кладётся в cookie `67cards.refresh`, `accessToken` — в `67cards.token` |
| Гостевые игровые вызовы (`/api/lobby/...`) | `X-Player-Token: <token>` передаётся явно в `headers` компонентами (`GamePanel`, `AuctionPanel`, `RoulettePanel`, `CasePanel`, `JeopardyPanel`, `join.vue`) |
| Вход в лобби | `X-Join-Request-Id` и `X-Join-Request-Secret`; на `join.vue` пара генерируется один раз на попытку (`crypto.randomUUID()` и 32 случайных байта `crypto.getRandomValues` → Base64URL), сохраняется в `sessionStorage` до подтверждения, чтобы повтор после обрыва не создал второго игрока |
| Медиа | `MediaImage.vue`, `MarketRevealVideo.vue`, `MediaUpload.vue`, `MarketVideoUpload.vue` делают `fetch` с `Authorization` (через `ensureFreshToken()`) или `X-Player-Token`, получают `Blob` и показывают через `URL.createObjectURL` |
| Загрузка файлов | `MediaUpload.vue`/`MarketVideoUpload.vue` отправляют `FormData` с `fetch` на `apiBase + путь`, добавляя `Authorization` |
| Сброс входа | `logout` вызывает NuxtAuth `signOut`, который дергает `POST /api/auth/logout` с refresh-токеном (отзыв семьи на сервере) и очищает клиентские cookies |

### Tuna и production

- **Tuna (локальный показ):** наружу публикуется только порт фронтенда `3000`; открывается `https://<tuna-домен>/67-cards/`. Same-origin запросы клиента идут на `https://<tuna-домен>/api/...` и проксируются Nuxt на `127.0.0.1:16768`. Домен Tuna должен быть в `vite.server.allowedHosts` (`nuxt.config.ts`) и в `CORS_ALLOWED_ORIGINS` (на случай запросов к внешнему API). Плагин `00.tuna-fetch.client.ts` оборачивает `window.fetch`: для same-origin URL, чей путь начинается с `/api/` или `/67-cards/api/`, добавляет заголовок `tuna-skip-browser-warning: 1`, чтобы Tuna не отвечал HTML-заглушкой подтверждения вместо JSON; для внешнего API заголовок не добавляется (чтобы не ломать CORS). Первое открытие HTML-страницы Tuna всё равно может показать предупреждение — его подтверждают один раз в браузере.
- **Production (статический фронт):** workflow `.github/workflows/frontend.yml` собирает `npm run generate` с `NUXT_APP_BASE_URL=/67-cards/` и `NUXT_PUBLIC_API_BASE=https://backend-ssnagin.ssngn.ru/67-cards`; запросы браузера идут на другой origin (`https://backend-ssnagin.ssngn.ru`), поэтому работают CORS и preflight из `CORS_ALLOWED_ORIGINS` (workflow backend добавляет `https://ssnagin.ssngn.ru`). Caddy на backend-домене снимает префикс `/67-cards` через `handle_path` и проксирует на `127.0.0.1:16768` (см. [07-deployment-and-ops.md](./07-deployment-and-ops.md)). `tuna-skip-browser-warning` для внешнего API не нужен и не добавляется.
- **Локально с внешним `NUXT_PUBLIC_API_BASE`:** если задать, например, `NUXT_PUBLIC_API_BASE=http://127.0.0.1:16768`, браузер пойдёт на backend напрямую (cross-origin); origin фронта (`http://127.0.0.1:3000`/`http://localhost:3000`) должен быть в `CORS_ALLOWED_ORIGINS`. Пустое значение предпочтительно для локальной разработки и Tuna — оно использует same-origin прокси Nuxt.

## 6.7. Связанные разделы

- [README архитектуры](./README.md)
- [01. Продукт и контекст](./01-product-and-context.md)
- [02. Backend](./02-backend.md)
- [03. Хранилища данных](./03-data-storage.md)
- [04. Живые игры](./04-live-games.md)
- [05. Frontend](./05-frontend.md)
- [07. Деплой и эксплуатация](./07-deployment-and-ops.md)
- [08. Тестирование](./08-testing.md)
- [09. Архитектурные решения](./09-decisions.md)
- [10. Риски и развитие](./10-risks-and-roadmap.md)
- Контракты режимов: [jeopardy-session-contract.md](../design/jeopardy-session-contract.md), [market-outcome-video-plan.md](../design/market-outcome-video-plan.md), [case-session-contract.md](../design/case-session-contract.md), [auction-session-contract.md](../design/auction-session-contract.md), [roulette-session.md](../design/roulette-session.md)
- [docs/HANDBOOK.md](../HANDBOOK.md) — исторический обзор (часть разделов устарела относительно текущего кода, см. [10-risks-and-roadmap.md](./10-risks-and-roadmap.md)).
