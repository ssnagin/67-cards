# 04. Живые игры

> Раздел описывает полный жизненный цикл живой игры 67 Cards: создание лобби, вход игроков, старт, раунды, все шесть механик, таймеры, роли и видимость, поллинг, динамический баланс, ручные корректировки и финальный рейтинг. Материал сверен с текущим кодом `backend/src/main/java/com/cards/modules/games/**`, схемой `backend/src/main/resources/db/migration/V1__baseline.sql`, контроллерами и frontend-компонентами.

## 0. Карта кода

| Файл / пакет | Ответственность |
|---|---|
| `backend/src/main/java/com/cards/modules/games/engine/GameService.java` | Конструктор мероприятий: чтение/сохранение черновика, валидация, публикация неизменяемой версии, импорт карточек из MongoDB |
| `backend/src/main/java/com/cards/modules/games/engine/LobbyService.java` | Открытие лобби, вход гостя/аккаунта, токен игрока, повторный вход, выход, исключение, закрытие, список активных сессий |
| `backend/src/main/java/com/cards/modules/games/engine/PlayService.java` | Фасад живой игры: старт, переходы раундов, закрытие раунда, ленивое завершение, ручные корректировки, авто-переход, делегирование командам режимов, выдача изображений/видео |
| `backend/src/main/java/com/cards/modules/games/engine/PlayViewReader.java` | Role-aware DTO `View` для всех экранов: скрытие вопроса/ответа/исхода/изображения по фазе и роли |
| `backend/src/main/java/com/cards/modules/games/engine/PlayViewSnapshot.java` | Внутренний контекст и адаптер сборки прежнего плоского `View`; не владеет транзакцией и не меняет HTTP-контракт |
| `backend/src/main/java/com/cards/modules/games/engine/QuizPlayViewReader.java` | Общая проекция вопроса QUIZ/JEOPARDY с учётом фазы, личного ответа и кэша опубликованных вопросов |
| `backend/src/main/java/com/cards/modules/games/engine/MarketPlayViewReader.java` | Проекция рынка: видимость банка и видео, личные ставки и доступный баланс |
| `backend/src/main/java/com/cards/modules/games/engine/JeopardyViewReader.java` | Role-aware DTO `JeopardyState`: поле, респондент, ответ, доступность выбора/ответа |
| `backend/src/main/java/com/cards/modules/games/engine/modes/QuizMode.java`, `JeopardyMode.java`, `MarketMode.java`, `AuctionMode.java`, `CaseMode.java`, `RouletteMode.java` | Транзакционная логика команд и расчётов каждого режима; экземпляры создаются в конструкторе `PlayService`, не являются Spring-бинами |
| `backend/src/main/java/com/cards/modules/games/rules/EconomyRules.java`, `AuctionRules.java`, `CaseRules.java` | Чистая целочисленная арифметика викторины/рынка, аукциона, кейса; не зависят от хранилища |
| `backend/src/main/java/com/cards/modules/games/engine/DynamicBalance.java` | Модификаторы позиции (штраф лидеру/бонус отстающим) и бросок кубика лидера |
| `backend/src/main/java/com/cards/modules/games/engine/JeopardyBuzzer.java` | Долговечная регистрация нажатий «Готов» с блокировкой строки сессии |
| `backend/src/main/java/com/cards/modules/games/persistence/PlayRepository.java`, `RankingSnapshotRepository.java`, `RankSnapshot.java`, `RankingPlayer.java`, `PublishedStage.java` | Общие SQL-операции и Hibernate-проекции для игрового движка |
| `backend/src/main/java/com/cards/modules/games/cache/PublishedQuestionCache.java` | Redis-кэш неизменяемых опубликованных вопросов (TTL 10 минут) |
| `backend/src/main/java/com/cards/modules/games/scheduling/PlayDeadlineScheduler.java` | Планировщик просроченных раундов и авто-перехода (каждую секунду) |
| `backend/src/main/java/com/cards/modules/games/api/GameController.java`, `LobbyController.java`, `PlayController.java`, `GameImageController.java`, `MarketVideoController.java` | REST-эндпоинты `/api/events/**`, `/api/sessions/**`, `/api/lobby/**`, изображения и видео игры |
| `backend/src/main/java/com/cards/modules/games/model/GameModels.java`, `LobbyModels.java`, `model/play/*.java` | Входные DTO и модели ответов (`View`, `JeopardyState`, `AuctionState`, `CaseState`, `RouletteState` и др.) |
| `backend/src/main/resources/db/migration/V1__baseline.sql` | Таблицы `game_sessions`, `session_players`, `game_rounds`, `game_*`, `event_version_*` |
| `frontend/app/pages/join.vue`, `frontend/app/pages/sessions/[id].vue`, `frontend/app/pages/sessions/[id]/display.vue`, `frontend/app/components/lobby/*`, `frontend/app/utils/content/case-reel.mjs` | Экраны игрока, ведущего, общего экрана и панели режимов |

---

## 1. Роли, идентификация и общие принципы

### 1.1 Участники

| Роль | Идентификация | Что видит и может |
|---|---|---|
| **Ведущий (host)** | JWT аккаунта (`Authorization: Bearer …`, claim `uid`); владелец мероприятия проверяется `PlayRepository.ownsGame(id, owner)` / `hostLock` / `hostSession` — `game_sessions.event_id → events.owner_id` | Управляет комнатой: открывает/закрывает лобби, запускает игру, переключает раунды, оценивает «Свою игру», фиксирует исходы рынка, запускает видео, закрывает торги, запускает кейс, делает ручные корректировки. Через host-эндпоинты получает host-проекцию DTO (включая правильные ответы и исходы там, где это разрешено фазой) |
| **Игрок (guest или аккаунт)** | Секретный токен игрока в заголовке `X-Player-Token` (43 символа base64url без padding). Аккаунт при входе использует JWT только для `/api/sessions/join`; далее играет по токену игрока | Отправляет ответы/ставки/«Готов», голосует за вопрос, видит личный баланс, свои ставки, доступные действия и публичную информацию. Правильные ответы, исходы и изображения ответа скрыты до `RESULT` |
| **Общий экран (презентация)** | Отдельная страница `/sessions/:id/display` (вложенный маршрут `sessions/[id]/display.vue`), открывается ведущим; требует JWT ведущего (middleware `auth`); использует host-эндпоинты `/api/sessions/**` | Показывает проекцию 1920×1080 (масштабируется под экран): код/QR в лобби, вопрос, таймер, счётчики, поле, колесо/ленту, результаты и рейтинг. Не имеет собственных команд и отдельного read-only токена — технически это авторизованный экран ведущего |
| **Автор** | JWT владельца мероприятия | Создаёт черновик и публикует версию; во время игры не участвует, но может быть тем же пользователем, что и ведущий |

### 1.2 Права на уровне HTTP (`SecurityConfig`)

- Публичные (`permitAll`): `POST /api/lobby/join`, `POST /api/lobby/{id}/leave`, `GET /api/lobby/{id}`, `GET /api/lobby/{id}/game`, `GET /api/lobby/{id}/game/jeopardy`, `GET /api/lobby/{id}/game/auction|roulette|case`, `POST /api/lobby/{id}/game/auction/bid`, `POST /api/lobby/{id}/game/roulette/bet`, `POST /api/lobby/{id}/game/jeopardy/ready|answer|select`, `POST /api/lobby/{id}/game/answer|bet`, `GET /api/lobby/{id}/game/images/{imageId}`. Доступ к ним контролирует сам backend через `X-Player-Token` (исключение — `join`: код/приглашение + лимитер; `joinAccount` — `/api/sessions/join` требует JWT).
- Все `/api/sessions/**`, `/api/events/**` требуют аутентификации JWT; дополнительно каждый метод проверяет владение сессией/мероприятием (`hostLock`/`hostSession`/`hostImage`/`games.get`/`publishFresh`). Чужая сессия → `404` («Игра не найдена»).
- `hostSession` читает сессию и проверяет её владельца одним запросом без блокировки; `hostLock` остаётся отдельным блокирующим путём для команд.
- Все игровые ответы выставляют `Cache-Control: no-store`; ошибки `LobbyException` возвращаются с кодом из исключения (`400`, `401`, `404`, `409`, `410`, `429`) и телом `{ "message": "…" }`.
- CORS preflight кэшируется на 3600 с (`SecurityConfig.corsConfigurationSource`), чтобы не платить OPTIONS за JSON-команды с `X-Player-Token`.

### 1.3 Сервер — единственный источник правды

- Время: `clock_timestamp()` PostgreSQL (`repository.dbNow()`), дедлайны и `opened_at` хранятся абсолютными `timestamptz`; клиенты получают `serverNow` в `View`, `AuctionState`, `CaseState`, `RouletteState` и вычисляют смещение часов (`Date.parse(serverNow) - Date.now()`).
- Порядок: очередь нажатий «Готов», ставки и голоса упорядочиваются в PostgreSQL под блокировкой строки `game_sessions` (`FOR UPDATE`).
- Случайность: исходы кейса и рулетки, выбор вопроса при голосовании, бросок кубика лидера генерируются на сервере (`SecureRandom` / `random()` в SQL) и сохраняются **до** показа клиентам. Анимации (лента кейса, колесо рулетки, кубик) только визуализируют уже сохранённый результат.
- Деньги/баллы: целочисленные расчёты в ledger `game_score_entries`; баланс — сумма записей (см. `03-data-storage.md`, раздел 2.7).
- При расчёте викторины и кейса ранговые модификаторы загружаются один раз на раунд, если есть положительные награды; начисления и округление не меняются.
- Начисления викторины, рынка, рулетки и новых результатов кейса вставляются пакетами до 500 строк с прежним `ON CONFLICT DO NOTHING`.
- Результаты кейса вставляются пакетно; баллы записываются только игрокам, чьи строки вернул `INSERT ... RETURNING`.
- Процентный сектор кейса использует общий снимок балансов активных игроков, полученный под блокировкой сессии.
- Ответ кейса получает балансы вместе с результатами по той же сессии; игроку возвращается только его результат.

---

## 2. Жизненный цикл живой игры

### 2.1 Статусы сессии

```mermaid
stateDiagram-v2
    [*] --> LOBBY: open (POST /api/events/{id}/sessions)
    LOBBY --> RUNNING: start (POST /api/sessions/{id}/game/start)
    LOBBY --> CLOSED: close / replaceExisting
    LOBBY --> EXPIRED: expires_at <= now (open/close или statusAt)
    RUNNING --> FINISHED: openNext исчерпал этапы/вопросы
    RUNNING --> CLOSED: close (досрочное завершение)
    FINISHED --> [*]
    CLOSED --> [*]
    EXPIRED --> [*]
```

- В БД `game_sessions.status` допускает `LOBBY | RUNNING | FINISHED | CLOSED | EXPIRED` (CHECK).
- `KICKED` — виртуальный статус из enum `LobbyModels.Status`, возвращаемый игроку в `GuestSession`, если его `session_players.kicked_at IS NOT NULL` (в БД не хранится).
- `EXPIRED` для лобби с истёкшим `expires_at` вычисляется лениво (`Room.statusAt`): в БД переводится при следующем `open/close` владельца; `join` и `guest` видят истёкшее лобби как недействующее.
- Переход `RUNNING → FINISHED` происходит только естественно, когда `openNext` не находит следующих этапов/вопросов/лотов; досрочное завершение ведущим переводит сессию в `CLOSED`, а не в `FINISHED`.

### 2.2 Создание лобби (`open`)

Эндпоинт: `POST /api/events/{eventId}/sessions?replaceExisting=false|true` (JWT владельца).

Правила `LobbyService.open(eventId, hostId, replaceExisting)` в одной `@Transactional`:
1. `SELECT id FROM users WHERE id=? FOR UPDATE` — сериализует открытие лобби всеми мероприятиями одного ведущего, в том числе между экземплярами backend.
2. `SELECT revision FROM events WHERE id=? AND owner_id=? FOR UPDATE` — блокирует мероприятие, фиксирует ревизию и сериализует с публикацией; чужое/несуществующее → `404`.
3. Помечает `EXPIRED` все `LOBBY` этого владельца с `expires_at <= now()`.
4. Ищет активные сессии владельца в статусах `LOBBY` или `RUNNING` (`FOR UPDATE OF s`):
   - если активна ровно одна и она от того же мероприятия — возвращает существующее лобби (повторный `open` идемпотентен; новый снимок при этом не создаётся);
   - если есть активные другие (другое мероприятие или несколько) и `replaceExisting=false` — `409`: «У вас уже есть активное лобби. Закройте его перед созданием нового.»;
   - если `replaceExisting=true` — все активные переводятся в `CLOSED` в этой же транзакции (если создание нового лобби ниже упадёт, старые останутся).
5. Вызывает `GameService.publishFresh(eventId, hostId, revision)` — **всегда создаёт новую опубликованную версию** из текущего черновика (даже без изменений), валидирует и копирует карточки из MongoDB. Ошибка валидации откатывает транзакцию.
6. Создаёт `game_sessions`: `id=UUID`, `invite_id=UUID`, `status='LOBBY'`, `created_at=now`, `expires_at=now+2h` (`LOBBY_TTL = Duration.ofHours(2)`).
7. Генерирует 6-значный цифровой `join_code` (`String.format("%06d", random.nextInt(1_000_000))`, ведущие нули сохраняются) и вставляет через `INSERT … ON CONFLICT (join_code) DO NOTHING`; до 32 попыток (`CODE_RETRIES`), иначе `503` «Не удалось выделить код».
8. Копирует настройки автоперехода из версии: `auto_advance_delay = v.auto_advance_delay`, `auto_advance_seconds = v.auto_advance_enabled ? v.auto_advance_delay : NULL` (далее сессия может переопределить их через `PUT /api/sessions/{id}/auto-advance`).
9. Возвращает `HostSession { id, code, inviteId, players: [], status: LOBBY }`.

Ограничения схемы: `join_code` глобально уникален; частичный уникальный индекс `game_sessions_open_version_idx (event_version_id) WHERE status='LOBBY'` не даёт иметь два открытых лобби на одну версию; `invite_id` уникален.

```mermaid
sequenceDiagram
    autonumber
    participant H as Ведущий (JWT)
    participant LC as LobbyController
    participant LS as LobbyService
    participant GS as GameService
    participant PG as PostgreSQL
    participant MG as MongoDB

    H->>LC: POST /api/events/{eventId}/sessions
    LC->>LS: open(eventId, hostId, replaceExisting)
    LS->>PG: SELECT users FOR UPDATE
    LS->>PG: SELECT events FOR UPDATE (revision)
    LS->>PG: UPDATE stale LOBBY -> EXPIRED
    LS->>PG: SELECT активные LOBBY/RUNNING FOR UPDATE
    alt одно активное лобби этого же события
        LS-->>H: HostSession существующей комнаты
    else есть активные и replaceExisting=false
        LS-->>H: 409
    else создаём новое
        LS->>GS: publishFresh(eventId, hostId, revision)
        GS->>MG: чтение decks/cards (через AccessService/CardService)
        GS->>MG: (advisory lock на deckId в PG)
        GS->>PG: INSERT event_versions + event_version_*
        GS->>PG: UPDATE events.published_version_id/revision
        LS->>PG: INSERT game_sessions (code, invite_id, expires_at=now+2h)
        LS->>PG: UPDATE auto_advance_* из event_version_game_settings
        LS-->>H: HostSession(id, code, inviteId, LOBBY)
    end
```

### 2.3 Приглашение, QR, вход игрока и восстановление

**Приглашение.** Ведущий и общий экран показывают 6-значный код и QR/ссылку, формируемую `useInviteUrl.ts`:
`<origin><app.baseURL>join?code=<code>&inviteId=<inviteId>` (например `/67-cards/join?code=123456&inviteId=<uuid>`). `inviteId` привязан к конкретной комнате и защищает от ситуации, когда старый QR/ссылка с переиспользованным кодом откроет другую сессию: `join`/`joinAccount` при наличии `inviteId` ищут комнату по паре `join_code + invite_id`. Поле `inviteId` в запросе необязательно (можно войти только по коду).

**Попытки входа** ограничиваются `LobbyJoinLimiter` (in-memory, `synchronized`, окно 1 минута): 60 запросов/мин на `request.getRemoteAddr()` и 1200/мин суммарно; превышение → `429` с `Retry-After: 60`. Лимитер не учитывает `X-Forwarded-For` и не распределён между экземплярами.

**Запрос входа:**
- Гость: `POST /api/lobby/join`, заголовки `X-Join-Request-Id: <uuid v4>`, `X-Join-Request-Secret: <32 случайных байта base64url без padding>`; тело `JoinRequest { code: "[0-9]{6}", name: 1..80 без управляющих символов, inviteId?: uuid, avatar?: "avatar-01".."avatar-20" }`.
- Аккаунт: `POST /api/sessions/join` (JWT обязателен), те же заголовки; тело `AccountJoinRequest { code, inviteId?, avatar? }`; имя берётся из `users.username` (обрезка пробелов, ограничение 80 code points; пустое/с управляющими символами → `400`), поэтому в одном лобби могут быть игроки с одинаковыми именами (гость и аккаунт, два гостя) — различаются по `playerId`.

**Токен игрока:**
- `token = base64url(HMAC-SHA256(serverKey, "67cards:lobby-player:v1:" + sessionId + ":" + requestId + ":" + secret))`, где `serverKey` — тот же `SecretKey` (HMAC-SHA256), что используется для JWT (`JwtConfig`). Токен детерминирован для пары `(session, requestId, secret)` — повтор запроса с теми же заголовками даёт тот же токен.
- В `session_players` хранится только `SHA-256(token)` (32 байта) в `token_hash`; сам токен и секрет запроса в БД не попадают.
- Клиент хранит токен и передаёт его в `X-Player-Token` на всех игровых запросах. Токен привязан к комнате: проверка идёт по `(session_id, token_hash, kicked_at IS NULL, left_at IS NULL)`.

**Алгоритм `join` (гость):**
1. Валидация имени (`strip`, не пустое, без ISO control).
2. Блокировка строки комнаты (`SELECT … FROM game_sessions WHERE join_code=? [AND invite_id=?] FOR UPDATE`). Комната принимается, если `statusAt(now) == LOBBY` или `status == RUNNING`; иначе `404` «Код или приглашение недействительны».
3. Вычисление токена/хеша. Поиск ранее принятого входа по `(session_id, join_request_id)`:
   - если найдено и `kicked_at/left_at` установлены → `410` GONE «Игрок уже покинул лобби или был удалён ведущим»;
   - если найдено, но имя или `token_hash` не совпали → `409` «Такой запрос на вход уже обработан с другими данными»;
   - иначе возвращается тот же `playerId`/`token` (идемпотентный повтор, в том числе после потери ответа).
4. Новый вход разрешён только при `room.status == LOBBY` (в `RUNNING` — `404` «Игра уже началась»).
5. Выбирается наименьшее свободное место 1..30 (`generate_series(1,30)` без активных `session_players` с `kicked_at IS NULL AND left_at IS NULL`); при отсутствии — `409` «В лобби уже 30 игроков».
6. `INSERT session_players(id, session_id, name, seat, token_hash, join_request_id)`; аватар кладётся в in-memory `AvatarRegistry` (не в БД). Возвращается `JoinResult { session: GuestSession(id, players активные, status), playerId, token }`.

**Алгоритм `joinAccount`:** дополнительно проверяет, что `join_request_id` в этой комнате не занят другим пользователем (`409`); ищет строку по `(session_id, user_id)`:
- если игрок уже есть:
  - неактивен (`kicked_at` или `left_at`) и комната не `LOBBY` → `410` «Повторный вход в начавшуюся игру недоступен»;
  - неактивен и комната `LOBBY` → переиспользует ту же строку: выдаёт новое свободное место, обновляет имя, `token_hash`, `join_request_id`, сбрасывает `kicked_at`/`left_at = NULL` (сохраняя `id` и историю, если она была);
  - активен → обновляет имя/`token_hash`/`join_request_id`, место и `player_id` сохраняются (переподключение без дубля, баллы не теряются);
- если строки нет: только `LOBBY`, свободное место, `INSERT … user_id=userId`.
- Уникальный частичный индекс `session_players_session_user_idx` не даёт создать второй активный/неактивный дубль аккаунта в комнате.

**Выход и исключение:**
- `POST /api/lobby/{id}/leave` (токен): под блокировкой строки сессии ставит `left_at = COALESCE(left_at, now())` для активного (не kicked) игрока; 0 обновлённых → `401`. Место освобождается (частичный уникальный индекс учитывает `left_at`), игрок перестаёт быть активным для ответов/готовности/ставок, но остаётся в `session_players` и в рейтинге (см. нюансы `left_at`/`kicked_at` в разделе 9).
- `POST /api/sessions/{id}/players/{playerId}/kick` (ведущий): под блокировкой строки лобби, только если `statusAt(now) == LOBBY` (в `RUNNING` — `409` «Лобби уже закрыто»); ставит `kicked_at = COALESCE(kicked_at, now())`; `404`, если игрок не найден. Исключённый игрок получает `KICKED` в `GET /api/lobby/{id}`; повтор его `join_request_id` → `410`.

**Восстановление на клиенте (`join.vue`):**
- Перед отправкой `join` в `sessionStorage` сохраняется `pending` (код, имя, аватар, `joinId`, секрет); повтор после сетевой ошибки использует те же `X-Join-Request-Id/Secret`.
- Успешная сессия (`{ id, playerId, token, code, inviteId, accountId }`) хранится в `sessionStorage`, а также в `localStorage` (`67cards:lobby:rooms`) для восстановления после закрытия вкладки.
- При открытии `/join?code=…&inviteId=…` клиент проверяет сохранённый токен через `GET /api/lobby/{id}` (статусы `CLOSED`/`KICKED` → забыть и предложить войти заново; `401/404/410` → забыть). Кнопка «Изменить данные» при неопределённом входе сначала повторяет `join` с прежними заголовками, чтобы разрешить возможный уже принятый вход, затем вызывает `leave` и только после этого сбрасывает попытку.
- `GET /api/lobby/{id}` при `kicked_at IS NOT NULL` возвращает `GuestSession(id, [], KICKED)`; при `EXPIRED` → `410`; при `CLOSED` → `GuestSession(id, [], CLOSED)` без списка игроков; иначе — активные игроки и статус.
- Общий экран опрашивает лобби до начала игры; в `RUNNING` и `FINISHED` получает статус из игрового ответа, без дополнительного запроса лобби на каждом цикле.
- При смене адреса презентации данные предыдущей комнаты очищаются; запоздавший ответ старой комнаты игнорируется.

```mermaid
sequenceDiagram
    autonumber
    participant P as Игрок (join.vue)
    participant LC as LobbyController
    participant LS as LobbyService
    participant PG as PostgreSQL
    participant AR as AvatarRegistry

    P->>P: сохранить pending {joinId, secret} в sessionStorage
    P->>LC: POST /api/lobby/join (X-Join-Request-Id, X-Join-Request-Secret, code,name,inviteId?,avatar?)
    LC->>LC: LobbyJoinLimiter.check(remoteAddr)
    LC->>LS: join(request, requestId, secret)
    LS->>PG: SELECT game_sessions WHERE join_code [AND invite_id] FOR UPDATE
    LS->>LS: token = HMAC(serverKey, "...:sessionId:requestId:secret"); hash=SHA-256(token)
    LS->>PG: SELECT session_players WHERE session_id, join_request_id
    alt повтор того же запроса
        LS-->>P: тот же playerId и token (или 409/410)
    else новый вход
        LS->>PG: проверка status == LOBBY и свободного места 1..30
        LS->>PG: INSERT session_players (token_hash, seat, join_request_id, user_id?)
        LS->>AR: put(playerId, avatar)
        LS-->>P: JoinResult { session, playerId, token }
    end
    P->>P: сохранить сессию (sessionStorage + localStorage)
    loop поллинг: 3 с в LOBBY, 1 с в RUNNING
        P->>LC: GET /api/lobby/{id} [X-Player-Token]
        LC-->>P: GuestSession (статус, активные игроки)
        opt RUNNING/FINISHED
            P->>LC: GET /api/lobby/{id}/game [X-Player-Token]
            LC-->>P: role-aware View
        end
    end
```

### 2.4 Старт игры

`POST /api/sessions/{id}/game/start` (JWT ведущего, `PlayService.start`):
- `hostLock(id, owner)` — блокировка строки сессии и проверка владельца;
- если статус уже `RUNNING` или `FINISHED` — возвращает текущий host-`View` (повторный старт безопасен);
- если статус не `LOBBY` или `dbNow() >= expires_at` → `409` «Лобби недоступно для запуска»;
- если нет ни одного активного игрока (`kicked_at IS NULL AND left_at IS NULL`) → `409` «Для начала игры нужен хотя бы один игрок»;
- читает `initial_balance` из `event_version_game_settings` и одним `INSERT ... SELECT` вставляет для выбранных активных игроков `game_score_entries(kind='INITIAL', round_id=NULL)` через `ON CONFLICT DO NOTHING` (уникальный частичный индекс `game_score_initial_once`);
- `UPDATE game_sessions SET status='RUNNING'`, затем `openNext(id, version, null)` — создаёт первый раунд/поле/лот;
- возвращает host-`View`. Старт идемпотентен по статусу: повтор после successful start не создаёт второй первый раунд и не дублирует `INITIAL`.

### 2.5 Раунды, переходы и завершение игры

`PlayService.openNext(sessionId, version, previous)`:
1. Загружает «плоский» список элементов версии:
   ```sql
   SELECT s.id, q.id, s.type, s.seconds, s.title
   FROM event_version_stages s
   LEFT JOIN event_version_questions q ON q.stage_id = s.id AND s.type = 'QUIZ'
   WHERE s.version_id = ? ORDER BY s.position, q.position
   ```
   Каждый вопрос `QUIZ` — отдельный элемент; `MARKET`, `ROULETTE`, `CASE` — один элемент на этап; `JEOPARDY` и `AUCTION` обрабатываются специально.
2. Если предыдущий раунд — `AUCTION`: ищет следующий лот этапа, ещё не встречавшийся в `game_auction_rounds` этой сессии (`ORDER BY position LIMIT 1`); если найден — открывает следующий раунд лота (`sequence_no = previous + 1`).
3. Если предыдущий — `JEOPARDY`: считает вопросы этапа, для которых в этой сессии ещё не было `game_rounds.question_id`; если остались — открывает новое поле `BOARD` (`sequence_no = previous + 1`).
4. Иначе находит индекс предыдущего элемента (по `stageId` и `questionId`, для `JEOPARDY` — по этапу) и берёт следующий; если элементов больше нет — `UPDATE game_sessions SET status='FINISHED' WHERE id=?` и возврат (отдельного финального снимка нет).
5. Тип следующего элемента:
   - `JEOPARDY` → `JeopardyMode.openBoard` (раунд `BOARD`, `opened_at=now`, `deadline=now`);
   - `AUCTION` → `AuctionMode.openAuction` (первый лот по позиции; `PREPARING`, `opened_at=now+6`, `deadline = TIMED ? opens+seconds : null`, строка `game_auction_rounds`);
   - `CASE` → `CaseMode.openCase` (`AUTO`: `PREPARING`, `opened_at=now+6`, `deadline=opens`; `HOST`: `AWAIT_RESULT`, `opened_at=deadline=now`; снимок рангов);
   - `QUIZ` без вопросов → `409` «В викторине нет вопросов» (на практике публикация не пропускает пустую коллекцию);
   - остальные (`QUIZ` с вопросом, `MARKET`, `ROULETTE`) → общий `PREPARING`: `opened_at = now + 6s`, `deadline = opens + seconds`, `question_id` (для QUIZ) и снимок рангов `rankingSnapshots.snapshot(sessionId, roundId)`. Общий 6-секундный `PREPARING` нужен, чтобы опрашивающие клиенты успели получить вопрос до старта таймера; в `PREPARING` текст вопроса скрыт (`PlayViewReader`).
6. `next` (`POST /api/sessions/{id}/game/next { roundId }`): только ведущий; статус `RUNNING` или `FINISHED` (иначе `409` «Игра не идёт»); сначала `settleDue(id)` (досрочно доводит наступившие сроки), затем если `round == null || round.id != expected || status == FINISHED` — возвращает текущий `View` (повтор не переключает дважды); требует `phase == RESULT` (иначе `409` «Сначала завершите текущий раунд»); вызывает `openNext`. После последнего элемента — `FINISHED`, `View` строится с итоговым рейтингом.

### 2.6 Закрытие и истечение лобби/сессии

`POST /api/sessions/{id}/close` (ведущий, `LobbyService.close`):
- под блокировкой строки сессии;
- если `status == RUNNING`, либо `status == LOBBY` и `statusAt(now) == LOBBY` → `UPDATE status='CLOSED'`;
- если `status == LOBBY`, но срок уже истёк (`statusAt != LOBBY`) → `UPDATE status='EXPIRED'`;
- остальные (`FINISHED`, уже `CLOSED`/`EXPIRED`) не меняются; возвращает `HostSession` (игроки — активные).
- На frontend ведущего кнопка называется по-разному: в лобби «Закрыть лобби», в идущей игре «Завершить сессию досрочно»; обе требуют inline-подтверждения и предупреждают, что отменить нельзя. «Завершить раунд» — отдельная кнопка в `GamePanel`/`JeopardyPanel`/`AuctionPanel`/`RoulettePanel` с собственным подтверждением и не взаимозаменяема с завершением сессии.
- Для игрока после `CLOSED`/`EXPIRED` `guestView` возвращает `410` «Игра закрыта»; `GET /api/lobby/{id}` возвращает `CLOSED` без списка игроков; `EXPIRED` → `410` «Приглашение в лобби истекло». Хост-`View` для `CLOSED` доступен (возвращает итоговые баллы).
- Истечение лобби: `expires_at = created_at + 2h`; автоматического фонового перевода в `EXPIRED` нет — статус вычисляется при чтении (`statusAt`) и фиксируется в БД при `open`/`close`.

---

## 3. Модель раунда, фаз и времени

### 3.1 Раунд

Таблица `game_rounds`: `id`, `session_id`, `stage_id`, `question_id` (nullable), `sequence_no` (уникален в сессии), `phase`, `opened_at`, `deadline` (nullable), `result` (nullable, 0..36), `result_at` (nullable). Текущий раунд сессии — строка с максимальным `sequence_no`.

Допустимые фазы (CHECK): **`BOARD`**, **`PREPARING`**, **`OPEN`**, **`AWAIT_RESULT`**, **`RESULT`**.

| Фаза | Смысл | Как возникает |
|---|---|---|
| `BOARD` | Поле «Своей игры»: вопрос ещё не выбран | `JeopardyMode.openBoard` (старт этапа и после каждого вопроса, пока остались несыгранные) |
| `PREPARING` | Отсчёт перед открытием (общий 6 секунд); вопрос/контент скрыт | `openNext` для QUIZ/MARKET/ROULETTE, `AuctionMode.openAuction` (TIMED и HOST), `CaseMode.openCase` (AUTO), `JeopardyMode.chooseJeopardy` после выбора вопроса |
| `OPEN` | Идёт приём действий (ответы/ставки/«Готов»/голоса — по режиму) | При наступлении `opened_at` в `settleDue` (переход из `PREPARING`) |
| `AWAIT_RESULT` | Приём действий закрыт, ведущий фиксирует результат/оценку | `MARKET` и `JEOPARDY` по истечении `deadline` или принудительно `close-round`; `JEOPARDY` без нажавших; `CASE` в режиме HOST; `QUIZ` принудительно из `close-round` (сразу `RESULT`) |
| `RESULT` | Результат раскрыт, начисления сделаны; доступен `next` | Завершение раунда режимом (`settle`, `settleMarket`, `finishJeopardy`, `closeAuctionRound`, `settleCase`, `settleRoulette`) |

```mermaid
stateDiagram-v2
    [*] --> PREPARING: openNext (QUIZ/MARKET/ROULETTE/AUCTION/CASE AUTO) или chooseJeopardy
    [*] --> BOARD: openBoard (JEOPARDY)
    [*] --> AWAIT_RESULT: openCase (CASE HOST)
    BOARD --> PREPARING: вопрос выбран (HOST/VOTE/ROUND_ROBIN)
    PREPARING --> OPEN: opened_at <= now (settleDue)
    PREPARING --> RESULT: CASE AUTO (opened_at <= now, settleCase)
    OPEN --> RESULT: QUIZ, ROULETTE, AUCTION, JEOPARDY, CASE HOST (см. таблицу фаз)
    OPEN --> AWAIT_RESULT: MARKET / JEOPARDY по дедлайну или close-round
    RESULT --> [*]: next → следующий раунд или FINISHED
```

> У `AWAIT_RESULT` проходит ожидание ведущего: для MARKET это выбор исхода/видео/раскрытие preset; для JEOPARDY — оценка ведущим (или завершение без ответившего); для CASE HOST — команда `spin`. У QUIZ `close-round` сразу завершает раунд в `RESULT`.

### 3.2 Время: `opensAt`, `deadline`, `serverNow`

- `opened_at` в БД — это момент **открытия** действия (`opensAt` в DTO): для `PREPARING`-раундов `openNext`/`chooseJeopardy`/`openAuction`/`openCase(AUTO)` записывают `now + 6s`. После перехода в `OPEN` значение не меняется, поэтому в `OPEN`/`RESULT` `opensAt` содержит прошедшую отметку старта.
- `deadline` — абсолютный дедлайн:
  - QUIZ, MARKET, ROULETTE: `opened_at + seconds` (из `event_version_stages.seconds`; у MARKET и QUIZ длительность в этапе версии);
  - JEOPARDY: `opened_at + seconds` после выбора вопроса;
  - AUCTION TIMED: `opened_at + seconds`, может продлеваться ставками (`extendedDeadline`); AUCTION HOST: `deadline = NULL` (торги закрывает только ведущий);
  - CASE: `deadline = opened_at` (фактически не используется как таймер приёма действий; у HOST `AWAIT_RESULT`, у AUTO завершение по `opened_at`).
- `serverNow` возвращается в `View` (всегда `SELECT clock_timestamp()`), `AuctionState`, `CaseState`, `RouletteState`. `JeopardyState` собственного `serverNow` не имеет — панель «Своей игры» использует `game.serverNow`/`game.opensAt`/`game.deadline` из `View`. Клиенты хранят `clockOffset = Date.parse(serverNow) - Date.now()` и отсчитывают таймер локально; расчёт скорости ответа на сервере использует только серверные `received_at` и `opened_at/deadline`.
- В `GamePanel` при `PREPARING` и достижении локального нуля счётчика запускается `fetchAtStart()`: опрос игрового состояния с интервалом 150 мс (при ошибке — 1000 мс), пока сервер не вернёт `OPEN` (или `RESULT` для CASE AUTO). Это нужно, потому что основной поллинг — 1 секунда, а вопрос должен открыться одновременно у всех.

### 3.3 Ленивое завершение на чтении и планировщик

`PlayRepository.needsSettlement(session)` — SQL-проверка, нужно ли срочно завершить/открыть текущий раунд:
- `PREPARING` и `opened_at <= clock_timestamp()`;
- `BOARD` JEOPARDY с `selection_mode='VOTE'`, `vote_close_mode='ALL'` и всеми активными игроками проголосовавшими (и хотя бы один голос есть);
- `OPEN` с наступившим `deadline` для AUCTION (`close_mode='TIMED'`), JEOPARDY, MARKET/QUIZ с `question_id IS NULL` (MARKET);
- `OPEN` QUIZ с вопросом: наступил `deadline` **или** число ответов активных игроков ≥ числа активных игроков.

Чтения `hostView`, `guestView`, `hostImage`, `guestImage`, `auctionHost`, `auctionGuest`, `caseHost`, `caseGuest`, `jeopardyDisplay/Host/Guest` при `status == RUNNING` и `needsSettlement == true` вызывают `settleLocked(id)` (отдельная write-транзакция с `FOR UPDATE` строки сессии, затем `settleDue`). После этого чтение идёт в `REPEATABLE_READ` read-only транзакции (`PlayService.inRead`). Если срок не наступил, чтение не ждёт блокировку комнаты.

`PlayService.settleDue(session, forced=false)`:
- для `BOARD` JEOPARDY при `needsSettlement` → `finishJeopardyVote`;
- `PREPARING` с наступившим `opened_at`: CASE → `settleCase`; остальные → `UPDATE phase='OPEN'`;
- `OPEN`:
  - CASE — ничего (ждёт `settleDue` не нужен; HOST запускает `spin`);
  - ROULETTE — при `forced` или `now >= deadline` → `settleRoulette`;
  - AUCTION — только TIMED и `deadline` наступил → `closeAuctionRound`; HOST не закрывается автоматически;
  - JEOPARDY — при `forced` или `now >= deadline` → `phase='AWAIT_RESULT'`;
  - MARKET (`question_id IS NULL`) — при `forced` или `now >= deadline` → `phase='AWAIT_RESULT'`;
  - QUIZ (`question_id IS NOT NULL`) — `quizMode.settle`: завершает, если `forced`, либо `now >= deadline`, либо ответили все активные игроки.

`PlayDeadlineScheduler` (`scheduled.fixedDelay = 1000`): каждую секунду ищет до 200 сессий в `RUNNING`, где последний раунд:
- `OPEN` с `deadline <= now`, или `PREPARING` с `opened_at <= now`, или
- `RESULT` QUIZ (`question_id IS NOT NULL`, тип этапа `QUIZ`) с `auto_advance_seconds IS NOT NULL` и `result_at + auto_advance_seconds <= now`.

Сессии сортируются по минимальному сроку; обрабатывается не более 50 за тик через `PlayService.settleTimed(session)`:
- `SET LOCAL lock_timeout = '250ms'` (занятая комната не задерживает остальные);
- `SELECT … FOR UPDATE` сессии; если `RUNNING` — `settleDue`; затем для QUIZ-`RESULT` проверяется наступление авто-перехода и вызывается `openNext`.
- Исключение по сессии → пауза 30 секунд (`retryAfter` в памяти) и `WARN` в лог; `offset` листает выборку при >200 просроченных.
- Планировщик НЕ содержит условия «все ответили в QUIZ» и `BOARD`-голосования — эти случаи закрываются лениво на чтении/команде (`needsSettlement`). Авто-переход работает **только для QUIZ** (результат раунда с вопросом); остальные режимы после `RESULT` ждут `next` ведущего.

### 3.4 Автоматический переход (QUIZ)

- Настройка хранится в мероприятии (`event_game_settings.auto_advance_enabled/auto_advance_delay`, копируется в `event_version_game_settings`) и переопределяется в сессии (`game_sessions.auto_advance_seconds` nullable, `auto_advance_delay` 3..120, по умолчанию 10).
- `GET /api/sessions/{id}/auto-advance` — host, возвращает `{ seconds: Integer|null, delay: int }` (hostLock). `PUT` — `{ seconds?, delay? }`: валидация 3..120, `seconds` и `delay` не должны расходиться, если переданы оба; `seconds=null` отключает авто-переход; при включении `result_at` текущего `RESULT`-раунда сбрасывается на `clock_timestamp()`, чтобы ведущий получил полный интервал. Изменение запрещено для `CLOSED`/`FINISHED`/`EXPIRED`.
- Frontend `AutoAdvanceSettings.vue`: чекбокс «Автоматически переходить после ответа», поле задержки, кнопка «Применить»; подпись уточняет, что результат рынка ведущий выбирает вручную.

---

## 4. Роли, видимость и role-aware DTO

### 4.1 `PlayViewReader.view(sessionId, player)`

Внутренний `View` остаётся плоским для логики режимов, но HTTP-сериализация
через `PlayViewResponse` отдаёт корневые `status`, `scores`, `serverNow`,
`availableBalance`, `leaderDraw` и вложенный `round` (либо `null`). Раунд содержит
`id`, `phase`, `type`, `stageTitle`, `opensAt`, `deadline` и `stage`: для
QUIZ/JEOPARDY — вопрос, для MARKET — ставки и статистику, для остальных
режимов — только изображение лота аукциона, если оно есть. Правила видимости
из таблицы ниже применяются до преобразования ответа. Поля в таблице относятся
к внутреннему `View`; на HTTP-уровне поля раунда и режима вложены.

`player == null` — host-проекция (её получают ведущий и общий экран через `/api/sessions/**`); `player != null` — проекция конкретного игрока (`/api/lobby/**`).

| Поле `View` | В `PREPARING` | В `OPEN` / `AWAIT_RESULT` | В `RESULT` | Игрок vs ведущий |
|---|---|---|---|---|
| `status`, `roundId`, `phase`, `type`, `stageTitle` | есть | есть | есть | одинаково |
| `question` | `null` | блоки вопроса (QUIZ) / текст события (MARKET) / вопрос JEOPARDY | есть | одинаково (ответ скрыт отдельно) |
| `options` | пусто | варианты QUIZ/MARKET; для JEOPARDY всегда пусто (устный вопрос, варианты исходной карточки не раскрываются) | есть | одинаково |
| `opensAt`, `deadline`, `serverNow` | есть | есть | есть | одинаково |
| `correctOption`, `correctOptions` | `null` / `[]` | `null` / `[]` | правильный вариант(ы) | только в `RESULT` для всех |
| `chosenOption`, `chosenOptions` | `null` / `[]` | только игрок — его выбор из `game_quiz_answers` | то же | ведущему не показываются |
| `image` | AUCTION — изображение лота; остальные `null` | MARKET — изображение события; AUCTION — изображение лота; остальные `null` | QUIZ/JEOPARDY — изображение ответа (если `image_id` и `source_deck_id`); MARKET — изображение события; AUCTION — изображение лота | одинаково; доступ к байтам — через `/game/images` с проверкой `currentImage` |
| `leaderDraw` | `null` | `null` | `game_leader_draws` текущего раунда (если есть) | одинаково |
| `scores` | есть (баланс и `change` только в `RESULT`) | есть | есть | все не-kicked игроки; `change` = сумма записей раунда только в `RESULT`, иначе 0 |
| `availableBalance` | только игрок: `balance` | только игрок: `balance - резерв` (MARKET — сумма обеих ставок, ROULETTE — сумма ставок, AUCTION — ведущая ставка игрока, иначе 0) | только игрок: `balance` | ведущему `null` |
| `betA/betB`, `betRevisionA/B` | игрок — его ставки; 0/0 | то же | то же | ведущему нули |
| `pool`, `marketStats` | только если `player == null || showPool`; иначе `null` | то же | то же | `MarketStats { playersA, playersB, amountA, amountB, visibleToPlayers }` |
| `presetOutcomeEnabled` | есть (флаг наличия preset, сам исход не раскрывается) | есть | есть | одинаково |
| `marketVideoAvailable`, `marketVideoStarted` | есть | есть | есть | одинаково (факт запуска видео виден игрокам) |
| `marketVideoId` | `null` | только ведущий (`player == null`) и только после `game_market_reveals` | — | игроку `null` |
| `answerRule` | из версии | из версии | из версии | одинаково |

- Для `status == FINISHED` или `CLOSED`, либо при отсутствии раунда возвращается «финальный» `View`: только `status`, `scores`, `serverNow`, `availableBalance` (игроку), `leaderDraw` последнего `RESULT`-раунда (если он был в `RESULT`), без вопроса/опций/раунда.
- Для `JEOPARDY` в фазе `BOARD` возвращается `View` с `type='JEOPARDY'`, `phase='BOARD'`, пустым вопросом; поле и ответ отдаёт `JeopardyViewReader`.
- Вопросы кэшируются в `PublishedQuestionCache` по `questionId` (блоки, варианты, `answer_rule`), правильный ответ в кэш не входит и читается отдельным запросом только при `RESULT`.
- При публикации правило ответа сохраняется вместе со строкой вопроса, без последующего обновления.
- Варианты вопроса публикуются многорядными вставками по 500, чтобы не превысить лимит параметров PostgreSQL; устные вопросы «Своей игры» без вариантов вставок не выполняют.
- При сохранении черновика и публикации рулетки 37 весов записываются одной операцией с сохранением номеров секторов.
- Три модификатора рангов и пять множителей рулетки публикуются пакетными вставками; в черновике множители рулетки и модификаторы рангов также записываются одной вставкой.
- Сектора кейса сохраняются и публикуются пакетно; черновик сохраняет исходные ID, опубликованная версия получает собственные.
- Лоты аукциона сохраняются и публикуются пакетно, с сохранением порядка и раздельными ID черновика и версии.
- При чтении списка черновиков лоты и настройки аукционов загружаются пакетами по мероприятиям и сопоставляются по паре ID мероприятия и этапа.
- Сектора и настройки кейсов при чтении черновиков загружаются такими же пакетами с составным ключом мероприятия и этапа.
- Веса, множители и настройки рулетки при чтении черновиков также загружаются пакетами по мероприятиям с сохранением порядка секторов и множителей.
- При чтении состояния лобби игроком хеш токена вычисляется один раз; проверка кика и чтение комнаты выполняются одним запросом, статус `KICKED` сохраняет приоритет.
- При промахе кэша текст и правило вопроса загружаются одним SQL-запросом; варианты — отдельным запросом.
- Единичный выбор и массив выбранных вариантов игрока читаются одной строкой; для старого `NULL`-массива используется единичный выбор. Ведущий не получает выборы игрока.
- В `RESULT` первый правильный вариант и упорядоченный список правильных вариантов формируются из одного чтения; до результата они не раскрываются.
- При проверке ответа викторины доступные и правильные позиции читаются одним запросом; правило `ANY`/`ALL` проверяется отдельно на сервере.
- Изображения: `GameImageController` (`GET /api/sessions/{id}/game/images/{imageId}` для ведущего, `GET /api/lobby/{id}/game/images/{imageId}` для игрока с токеном) вызывает `PlayService.hostImage/guestImage` → `requireImage(id, imageId)` → `currentImage(sessionId)`:
  - `CLOSED/EXPIRED/FINISHED` → `null` → `404`;
  - `JEOPARDY`/`BOARD` и любая `PREPARING` → `null`;
  - `AUCTION` → изображение текущего лота (`events/<eventId>`), доступно в любой фазе;
  - вопрос с `question_id` → только `RESULT`, только при наличии `image_id` и `source_deck_id`, scope `decks/<source_deck_id>`;
  - MARKET → изображение события из `event_version_market_settings` (`events/<eventId>`).
  Любой другой `imageId` → `404` «Изображение недоступно». Байты читаются из Garage, ответ `image/webp`, `no-store`, `nosniff`.

### 4.2 `JeopardyViewReader.read(id, host, player)`

| Поле `JeopardyState` | Ведущий (`host=true, player=null`) | Игрок (`player != null`) / общий экран (`host=false, player=null`) |
|---|---|---|
| `categories[].questions[] { id, points, played }` | всё поле, `played` — был ли раунд с этим `question_id` в сессии | то же |
| `respondentId/Name/Avatar` | текущий отвечающий (первый нажавший «Готов» среди активных, ещё не имеющих ответа) или в `RESULT` — ответивший с максимальной позицией нажатия | то же |
| `answer` (блоки ответа) | в `RESULT`, а также в `OPEN`/`AWAIT_RESULT` (ведущему для оценки) | только в `RESULT` |
| `correctOption`, `correctOptions` | в `RESULT` или в `OPEN`/`AWAIT_RESULT` | только в `RESULT` |
| `answerMode` | значение `repository.questionAnswerMode(round)` — **сейчас всегда `"MANUAL"`** | то же |
| `canAnswer` | `false` (player == null) | `true` только если игрок — респондент, режим `"CHOICE"` и фаза `OPEN`/`AWAIT_RESULT`; фактически всегда `false` из-за `MANUAL` |
| `correct` | `result == 1` в `RESULT` (или `null`) | то же |
| `selectionMode`, `voteCloseMode`, `myVote`, `votes`, `voters` | есть; `myVote` только для игрока | есть |
| `selectorId/Name/Avatar` | только в `BOARD` при `ROUND_ROBIN` — следующий выбирающий | то же |
| `canSelect` | `false` | `true` для игрока в `BOARD`, если (`VOTE` и он ещё не голосовал) или (`ROUND_ROBIN` и он — текущий выбирающий) |

- `jeopardyHost` (`/api/sessions/{id}/game/jeopardy`) — `host=true`;
- `jeopardyDisplay` (`/api/sessions/{id}/display/jeopardy`) — `host=false, player=null` (общий экран не видит ответ до `RESULT`);
- `jeopardyGuest` (`/api/lobby/{id}/game/jeopardy`) — `host=false, player=<игрок>`.
- При запросе не-JEOPARDY раунда все три метода возвращают `409` «Сейчас не „Своя игра“».

### 4.3 Прочие role-aware состояния

| DTO | Ведущий | Игрок |
|---|---|---|
| `AuctionState` | `bids` — все активные ставки (по убыванию суммы, затем по времени/id), `viewerId=null`, `myBid=null`, `balance=null`, `leaderId/Name/Avatar`, `currentBid`, `minimumBid`, `lot`, `winner*`, `winningBid`, `opensAt`, `deadline`, `closeMode`, `serverNow` | `bids=[]`, `viewerId=playerId`, `myBid` — максимальная ставка игрока в раунде (или `null`), `balance` — текущий баланс; лидер и текущая ставка видны всем |
| `CaseState` | `results` — результаты всех игроков (после `RESULT`), `myResult=null` | `results=[]`, `myResult` — только своя строка результата; до `RESULT` оба пусты; `sectors` (возможные секторы) видны всем |
| `RouletteState` | `availableBalance=null`, `change=null`, `bets=[]` | `availableBalance` — баланс минус зарезервированные ставки (в `RESULT` — просто баланс), `change` — итоговое изменение из ledger только в `RESULT`, `bets` — свои ставки; `result` (число 0..36) всем только после `RESULT` |

### 4.4 Чего не видят игроки

- Количество, состав и типы будущих этапов (в `View` нет списка этапов и номера «из N»; `roundId` есть, но следующих раундов нет).
- Текст вопроса до открытия (`PREPARING` → `question=null`; для JEOPARDY в `BOARD` вопроса нет).
- Правильные ответы/исходы/правильные варианты и изображение ответа до `RESULT` (`correctOption=null`, `answer=null`, `image=null`).
- Чужие персональные данные: ставки других игроков (MARKET/ROULETTE), их результаты кейса (только свои), их `availableBalance`; ставки аукциона видны игрокам только как лидер/текущая ставка (история — только ведущему).
- Видео раскрытия: игрок не получает `marketVideoId` и не имеет эндпоинта потока; он видит только флаг `marketVideoStarted` и текст ожидания.
- Токены: `token_hash` не возвращается; `session_players.user_id` не раскрывается в игровых DTO.

---

## 5. Поллинг и синхронизация

WebSocket/SSE в проекте **нет**: все обновления доставляются периодическим HTTP-поллингом. Каждый опрос — отдельные запросы к backend и PostgreSQL (при промахе кэша — ещё к Redis/вопросу), с заголовком `X-Player-Token` для игрока или JWT для ведущего/экрана.

| Экран / компонент | Что опрашивает | Интервал | Особенности |
|---|---|---|---|
| `pages/sessions/[id].vue` (ведущий) | в `LOBBY`/`CLOSED`/`EXPIRED` — `GET /api/sessions/{id}`; в `RUNNING`/`FINISHED` — только `GET /api/sessions/{id}/game` (статус берётся из `View.status`) | 3000 мс в лобби, 1000 мс в игре и финале | Таймер `setTimeout` после завершения предыдущего запроса; `generation` отбрасывает устаревшие ответы; действия обновляют состояние ответом команды и перезапускают опрос; при `CLOSED` опрос останавливается |
| `pages/join.vue` (игрок) | `GET /api/lobby/{id}` (в `RUNNING` пропускается, если статус уже `RUNNING`), затем `GET /api/lobby/{id}/game` | 3000 мс до старта, 1000 мс в игре/финале | Ошибка сети не останавливает опрос: показывается предупреждение «Связь потеряна…», действия блокируются; `401/410` — доступ истёк; `CLOSED`/`KICKED` — терминальные сообщения; ответ команды (`updateGame`) сразу применяет `View` и перезапускает цикл через 1 с |
| `GamePanel.vue` (ведущий и игрок) | использует переданный `View`; локальный таймер 50 мс; в `PREPARING` при нуле — внеочередной `fetchAtStart()` | 50 мс локально; 150 мс/1000 мс при ожидании `OPEN` | Смещение часов по `game.serverNow`; при смене `roundId` сбрасываются локальные выборы/подтверждения; для `ROULETTE` и `CASE` рейтинг и изменения скрыты до события `revealed` от панели (окончание анимации) |
| `JeopardyPanel.vue` | `GET /api/sessions/{id}/game/jeopardy` или `/api/lobby/{id}/game/jeopardy`; при смене респондента/раунда/фазы дополнительно `GET …/game` и `emit('updated')` | 2000 мс (таймер 250 мс локально) | Команды применяют ответ сразу и запускают фоновое обновление; двойной опрос (панель + страница) — осознанная цена независимого обновления поля |
| `AuctionPanel.vue`, `CasePanel.vue`, `RoulettePanel.vue` | соответствующий режимный GET (`/game/auction|case|roulette` или `/lobby/...`) | 1000 мс (локальные тикеры 250/500 мс) | `AuctionPanel` дополнительно опрашивает сервер при локальном нуле таймера (`lastFetch > 500ms`); pending-команды ставок хранятся в `sessionStorage` и переотправляются с тем же `commandId` |
| `pages/sessions/[id]/display.vue` (общий экран) | последовательно: `GET /api/sessions/{id}`; если `RUNNING`/`FINISHED` — `GET /api/sessions/{id}/game`; затем режимный display-эндпоинт (`display/jeopardy` или `auction`/`roulette`/`case`) для текущего типа | 1000 мс после завершения предыдущего цикла (локальные часы 250 мс) | Авторизован JWT ведущего; рисует фиксированный холст 1920×1080 и масштабирует его; анимации RouletteWheel/SkinReel запускаются по появлению `result`/`phase=RESULT` и длятся 5.8 с / 4.2 с |

**Синхронизация и ограничения подхода:**
- Сервер авторитетен по времени и состоянию: команда возвращает актуальный снимок, поэтому интерфейс обновляется сразу после ответа API, не дожидаясь следующего опроса.
- Ленивое завершение на чтении означает, что даже при отсутствии ведущего истёкший раунд закроется при первом чтении (игроком, ведущим, экраном) или планировщиком (в течение ~1 с).
- Нагрузка линейно растёт от числа открытых экранов: в комнате с 30 игроками, ведущим и общим экраном — до ~32 запросов игрового состояния в секунду плюс режимные запросы панелей (у активных игроков — ещё 1 запрос/с на панель соответствующего режима; у ведущего — панель + страница). Риски и возможные направления оптимизации (снимок комнаты в Redis, WSS/SSE) описаны в [карте рисков](./10-risks-and-roadmap.md) и статическом аудите [`OPTIMIZATIONS.md`](../../OPTIMIZATIONS.md).
- В `useApi` нет таймаута запроса: зависший запрос задерживает следующий опрос; для команд изменения состояния это означает неопределённый результат, поэтому клиентские повторы опираются на `commandId`/ревизии/идемпотентность. См. также [`OPTIMIZATIONS.md`](../../OPTIMIZATIONS.md).
- Гонки опросов и действий смягчены счётчиками `generation` (устаревшие ответы игнорируются), сохранением pending-команд в `sessionStorage` (повтор с тем же `commandId` после перезагрузки/сетевой ошибки) и проверкой `phase/roundId` на сервере.

---

## 6. Режимы

Общие для всех режимов правила:
- ведущий — владелец сессии (`hostLock`/`hostSession`), игрок — по `X-Player-Token`;
- любая изменяющая команда идёт в транзакции с блокировкой строки `game_sessions` (`FOR UPDATE`), затем проверяет статус `RUNNING`, текущий раунд, фазу, дедлайн по серверному времени;
- повтор команды не должен давать двойной эффект (см. таблицу идемпотентности в `03-data-storage.md`, 6.3);
- после `RESULT` ведущий нажимает «Далее» (`POST /api/sessions/{id}/game/next { roundId }`), кроме финала;
- все анимации лишь визуализируют сохранённый сервером результат; при `prefers-reduced-motion` анимация отключается/результат показывается сразу.

### 6.1 QUIZ — викторина

**Настройки (черновик → версия):** `seconds` (1..3600), `points` (0..1e6, базовая стоимость), `speed_bonus` (0..1e6), `wrong_penalty` (0..1e6). В версии `points`/`seconds` лежат в `event_version_stages`, `speed_bonus`/`wrong_penalty` — в `event_version_quiz_settings`.

**Контент:** этап привязан к коллекции MongoDB типа `QUIZ` (`deck_id`); при публикации все карточки копируются по порядку в `event_version_questions` (Tiptap-документ разделяется на вопрос и ответ) и `event_version_options`. `answer_rule`: `ANY` — ровно один вариант, правильный при попадании в правильный; `ALL` — нужно выбрать все правильные варианты (порядок не важен, нормализуется сортировкой и дедупликацией; дубли и пустой выбор отклоняются). Правильные ответы могут быть множественными (`correctOptions`). **Свободного ввода текста в текущем QUIZ нет:** публикация требует у карточки минимум два различных варианта и хотя бы один правильный (`QuizQuestion.choices`), а API принимает только позиции вариантов.

**Фазы:** `PREPARING` (6 с, вопрос скрыт) → `OPEN` (таймер `seconds`) → `RESULT` (при дедлайне, ответе всех активных игроков или `close-round` ведущего). Если все активные ответили, `settleDue` вызывается прямо в обработчике ответа — раунд закрывается не дожидаясь таймера. Ведущий может досрочно завершить вопрос кнопкой «Завершить вопрос» (`POST /api/sessions/{id}/game/close-round { roundId }`, подтверждение) — это переводит в `RESULT` с расчётом по уже данным ответам.

**API:**

| Метод и путь | Кто | Тело | Что делает |
|---|---|---|---|
| `GET /api/lobby/{id}/game` | игрок | `X-Player-Token` | role-aware `View` (вопрос/варианты в `OPEN`, правильный ответ/выбор/изображение в `RESULT`) |
| `POST /api/lobby/{id}/game/answer` | игрок | `{ roundId, option }` или `{ roundId, options: [...] }` | принимает один ответ; возвращает `View` |
| `POST /api/sessions/{id}/game/close-round` | ведущий | `{ roundId }` | досрочно завершает раунд (для QUIZ/MARKET/JEOPARDY/ROULETTE; для AUCTION запрещён) |
| `POST /api/sessions/{id}/game/next` | ведущий | `{ roundId }` | следующий вопрос/этап (после `RESULT`) |

**Приём ответа (`QuizMode.answer`):** `lockRunning` → `player` → `settleDue` (переводит `PREPARING` в `OPEN`, если `opened_at <= now`) → проверка `round.id == roundId`, `question_id != null`, тип `QUIZ`; нормализация выбора (`1..100`, неотрицательные, без дублей, сортировка); если ответ уже есть: тот же выбор → вернуть `View`, другой → `409` «Ответ уже принят»; требуется `phase == OPEN` и `now < deadline`, иначе `409` «Время ответа истекло»; проверка выбора по `event_version_options`/`answer_rule`; `INSERT game_quiz_answers(round_id, player_id, option_position=первый, received_at=now, option_positions, correct)`; повторный `settleDue`. Игрок может ответить только один раз; после фиксации изменить ответ нельзя. `received_at` — серверное время, а не время прихода HTTP.

**Расчёт (`QuizMode.settle` → `EconomyRules.quiz` → `DynamicBalance.reward`):**
- проверка условия завершения: `forced` или `now >= deadline` или число ответов активных игроков (`kicked_at IS NULL AND left_at IS NULL`) ≥ числа активных;
- для каждого ответа (join с вариантом; fallback на `option.correct` для старых записей): `elapsed = max(0, received_at - opened_at)`, `duration = deadline - opened_at` (равна `seconds` этапа, т.к. `opened_at` — момент открытия таймера);
- `EconomyRules.quiz(correct, points, bonus, penalty, elapsed, duration)`:
  - неверный → `-wrong_penalty` (штраф может быть 0 → 0);
  - верный → `points + floor(bonus * (duration - elapsed) / duration)` — бонус за скорость линейно убывает до нуля к дедлайну; при `elapsed >= duration` или некорректных параметрах — `IllegalArgumentException`;
- положительный результат проходит `DynamicBalance.reward(...)` (штрафы позиции/бонусы отстающим; отрицательные значения не меняются);
- запись в ledger `kind='QUIZ'`, `ON CONFLICT DO NOTHING` (уникальный частичный индекс `(round_id, player_id)`);
- `DynamicBalance.draw(session, round)` (бросок кубика лидера, если включён);
- `phase='RESULT'`, `result_at=clock_timestamp()`; `result`-число раунда не заполняется (ответ раскрывается через `correctOptions`).

**Защита от гонок/повторов:** блокировка сессии сериализует ответы; PK `(round_id, player_id)` и проверка `previous` не дают перезаписать ответ; уникальный индекс ledger не даёт начислить дважды; `settleDue` можно вызвать повторно — после `phase='RESULT'` условие `phase OPEN` ложно; `close-round` при неверном `roundId` возвращает текущий View без изменений.

**UI:** `GamePanel.vue`: для `QUIZ` показывает блоки вопроса через `BlocksView`, таймер «До закрытия: примерно N сек.» (после `Приготовьтесь: начало через N сек.`), варианты: при `answerRule != ALL` — кнопки одиночного выбора (ответ отправляется сразу по нажатию); при `ALL` — чекбоксы и кнопка «Ответить»; выбранные/правильные варианты подсвечиваются в `RESULT` (✓/✕), показывается вердикт игрока, изображение ответа (только `RESULT`), ведущему — кнопки «Завершить вопрос» (подтверждение) и «Далее»; рейтинг с изменениями показывается в `RESULT`/`FINISHED`; кубик лидера — баннер с гранью и балансом до/после. Общий экран показывает вопрос, варианты, таймер, рейтинг; текст ответа/изображение — в `RESULT`.

### 6.2 JEOPARDY — «Своя игра»

**Настройки:** `seconds` (1..3600 — время на вопрос), `wrong_penalty` (nullable 0..1e6; `NULL` означает штраф, равный стоимости вопроса), `answer_mode` (`MANUAL | CHOICE` в схеме/DTO), `manual_bonus_percent` (100..1000, по умолчанию 100), `selection_mode` (`HOST | VOTE | ROUND_ROBIN`, по умолчанию `HOST`), `vote_close_mode` (`ALL | HOST`, по умолчанию `ALL`).

> **Текущее фактическое поведение:** `PlayRepository.questionAnswerMode(round)` возвращает константу `"MANUAL"` независимо от сохранённого `answer_mode`. Поэтому:
> - `JeopardyState.answerMode` всегда `"MANUAL"`, `canAnswer` всегда `false`;
> - `POST /api/lobby/{id}/game/jeopardy/answer` всегда отвечает `409` «Ответ оценивает ведущий» (ветка `CHOICE` в `JeopardyMode`/`JeopardyViewReader` присутствует, но недостижима);
> - все ответы оцениваются ведущим вручную. Настройка `answer_mode=CHOICE` сохраняется и публикуется, но на игру сейчас не влияет. Это расхождение с контрактом `docs/design/jeopardy-session-contract.md` и UI-ожиданиями; зафиксировано в разделе 9.

**Поле и публикация:** при публикации этап JEOPARDY получает категории (`event_version_jeopardy_categories`) и вопросы (`event_version_jeopardy_questions`: `question_id`, `category_id`, `points`). Если у этапа задан `deck_id`, коллекция должна быть типа `JEOPARDY`, все карточки распределены по её категориям, стоимость — `card.points` (по умолчанию 100), пустые категории отбрасываются. Вопросы JEOPARDY хранятся без вариантов (`event_version_options` пуст): `QuizQuestion.fromJeopardy` берёт текст вопроса и ответ (для старых карточек без текстового ответа — правильные `quizOptions` склеиваются в текст), вложенные медиа-блоки запрещены, `image_id`/`source_deck_id` сохраняются и показываются только в `RESULT`.

**Раунды:** на этап создаётся раунд `BOARD` (`question_id=null`); после выбора вопроса тот же раунд переходит в `PREPARING` (`question_id=вопрос`, `opened_at=now+6`, `deadline=opens+seconds`), затем `OPEN` → `AWAIT_RESULT` (по дедлайну или `close-round`) → `RESULT`; после `RESULT` ведущий нажимает «Далее» — если остались несыгранные вопросы этапа, создаётся новый `BOARD` со следующим `sequence_no`; после последнего вопроса этап завершается и открывается следующий этап сценария.

**Выбор вопроса:**
- `HOST`: `POST /api/sessions/{id}/game/jeopardy/select { roundId, questionId }` — только ведущий; проверяет `selection_mode == HOST`, `phase == BOARD`, что вопрос принадлежит этапу и ещё не игрался в этой сессии (`NOT EXISTS game_rounds с этим question_id`); переводит раунд в `PREPARING`, сохраняет снимок рангов. Повтор с тем же `questionId` при уже выбранном вопросе возвращает `View` (идемпотентность).
- `VOTE`: `POST /api/lobby/{id}/game/jeopardy/select { roundId, questionId }` — игрок; вопрос должен принадлежать этапу и быть несыгранным; `INSERT game_jeopardy_votes(round_id, player_id, question_id) ON CONFLICT (round_id, player_id) DO NOTHING`; затем читается фактически записанный голос: если он отличается от присланного → `409` «Ваш голос уже принят»; если `vote_close_mode == ALL` и не осталось активных игроков без голоса → `finishJeopardyVote`; при `HOST` — ведущий закрывает голосование `POST /api/sessions/{id}/game/jeopardy/close-vote { roundId }` (кнопка «Завершить голосование», доступна только при `BOARD`/`VOTE`, требует хотя бы один голос). `finishJeopardyVote` выбирает вопрос с максимальным числом голосов активных игроков, при равенстве — случайно (`ORDER BY count(*) DESC, random() LIMIT 1`), под блокировкой сессии; затем `chooseJeopardy` (как HOST-выбор, но без записи `selector`). Повтор голоса после смены фазы: если зафиксирован тот же голос/выбор — возвращает `View`.
- `ROUND_ROBIN`: `POST /api/lobby/{id}/game/jeopardy/select` — игрок, за которым сейчас очередь. `PlayRepository.nextSelector(session, round)`: находит место (`seat`) игрока из последней более ранней записи `game_jeopardy_selectors` этого этапа в этой сессии (или 0, если выборов ещё не было), затем выбирает активного игрока (`left_at IS NULL AND kicked_at IS NULL`) с минимальным местом `> previousSeat`, иначе с минимальным местом среди всех (закольцовка). Выбранный вопрос фиксируется, в `game_jeopardy_selectors(round_id, player_id)` пишется игрок. Чужой игрок получает `409` «Сейчас выбирает другой игрок».

**Фаза вопроса, «Готов» и оценка:**
- В `OPEN` игроки нажимают «Готов!»: `POST /api/lobby/{id}/game/jeopardy/ready { roundId }` → `JeopardyBuzzer.press` (отдельный `@Transactional`): блокировка строки `game_sessions` `FOR UPDATE` (та же, что у остальных команд комнаты), проверка токена/активного игрока; если для `(round_id, player_id)` уже есть нажатие — возвращается прежняя квитанция `Receipt { roundId, playerId, position, receivedAt }` даже после закрытия раунда; иначе требуется `status == RUNNING`, текущий раунд, `phase == OPEN`, `deadline > clock_timestamp()`, тип `JEOPARDY`; `position = count(presses по round) + 1`, `received_at = clock_timestamp()`, `INSERT game_jeopardy_presses(round_id, player_id, position, received_at)`. Уникальны `(round_id, player_id)` и `(round_id, position)`. Время в квитанции — время регистрации в PostgreSQL под блокировкой, а не время получения HTTP-запроса (требование NF.1.1).
- `JeopardyMode.readyJeopardy` возвращает квитанцию; frontend показывает «Готовность принята. Ваша позиция: N». Кнопка доступна только в `OPEN` и пока `readyPosition` не получен.
- Респондент (`currentRespondent`): игрок с минимальной позицией среди активных нажавших, у которого ещё нет строки `game_jeopardy_answers` за этот раунд. Ведущий может закрыть приём готовности: `POST /api/sessions/{id}/game/close-round` (подтверждение «Закрыть приём готовности») → `settleDue(forced=true)`: если раунд в `OPEN` (или в `PREPARING`, но `opened_at` уже наступил — тогда он сначала переходит в `OPEN`), раунд переводится в `AWAIT_RESULT`; если `PREPARING` ещё не дошёл до `opened_at`, вызов возвращается без изменений. На практике кнопка доступна в `OPEN`. После `AWAIT_RESULT` новые нажатия «Готов» отклоняются.
- Оценка ведущим: `POST /api/sessions/{id}/game/jeopardy/judge { roundId, correct: boolean, respondentId?: uuid }` (`judgeJeopardy(..., expectedPlayer, checkPlayer=true)`): проверяет владельца, `RUNNING`, текущий раунд, тип `JEOPARDY`; если уже `RESULT` — возвращает `View`, если `round.result` совпадает с `correct` (иначе `409` «Оценка уже сохранена»); допустимые фазы `OPEN` и `AWAIT_RESULT`; вычисляет текущего респондента; если `checkPlayer` и респондент есть (и режим `CHOICE` — сейчас невозможно) → конфликт; если `checkPlayer` и `respondentId` не равен текущему респонденту → `409` «Очередь ответа изменилась. Обновите оценку» (защита от оценки уже сменившегося игрока); если респондента нет и (`correct=true` или фаза не `AWAIT_RESULT`) → `409` «Игроки ещё не нажали „Готов“»; если респондент есть — `INSERT game_jeopardy_answers(round_id, player_id, correct)` (PK не даёт вставить повторно; `option_position`/`option_positions` — `NULL`); затем `finishJeopardy`.
- `finishJeopardy`: читает `points` вопроса, `coalesce(wrong_penalty, points)` и `manual_bonus_percent`; если респондент есть — начисляет `correct ? points * manual_bonus_percent / 100 : -penalty` через `DynamicBalance.reward` и ledger `kind='JEOPARDY'` (уникальный индекс `(round_id, player_id)`). При **неверном** ответе, если ещё остался следующий респондент (следующий по позиции без ответа), раунд **не** завершается: возвращается `View`, очередь переходит к следующему нажавшему; при отсутствии следующего — `DynamicBalance.draw`, `phase='RESULT'`, `result=0`. При **верном** — `draw`, `phase='RESULT'`, `result=1`. Если респондента не было и ведущий в `AWAIT_RESULT` подтвердил «Завершить вопрос» (`correct=false`) — без записи в `game_jeopardy_answers` и без баллов, `draw`, `phase='RESULT'`, `result=0`.

**Ответ вариантами (`CHOICE`) — спящая ветка:** в `JeopardyMode.answerJeopardy` (если бы режим был включён) проверяются нормализация выбора, повтор (тот же выбор → `View`, другой → `409`), фаза `OPEN|AWAIT_RESULT`, что игрок — респондент, правильность через `play.checkSelection`, затем запись в `game_jeopardy_answers` с `option_position/option_positions` и `finishJeopardy`. В текущем коде недоступна (см. выше).

**Защита от гонок:** все команды, включая `JeopardyBuzzer.press`, берут одну блокировку строки `game_sessions FOR UPDATE`; это упорядочивает одновременные нажатия, голоса, выборы и оценки между экземплярами; уникальные индексы `(round_id, position)`, `(round_id, player_id)` страхуют от дублей; `selector` пишется один раз (PK `round_id`); при голосовании `ON CONFLICT DO NOTHING` + перечитывание голоса.

**UI:** `JeopardyPanel.vue` (2 с поллинг): в `BOARD` рисует таблицу «категории × стоимости» (`jeopardy-board.mjs`), отмечает сыгранные ✓, кнопки выбора активны только у ведущего при `HOST` или у игрока с `canSelect`; для `VOTE` показывает счётчик голосов `votes / voters`, кнопку закрытия голосования у ведущего; для `ROUND_ROBIN` — имя/аватар выбирающего; в вопросе — текст через `BlocksView`, таймеры `opensIn`/`closesIn`, кнопка «Готов!» у игрока в `OPEN`, у ведущего — «Закрыть приём готовности» (подтверждение), панель оценки «Ответ верный»/«Ответ неверный» (или «Завершить вопрос» при отсутствии респондента) с подтверждением, в `RESULT` — вердикт и текст ответа (ведущему или в `RESULT` игроку; ведущий также видит ответ в `OPEN`/`AWAIT_RESULT` для оценки), кнопка «Далее». Общий экран в `BOARD` показывает поле и статус режима выбора (ведущий/голосование N/M/очередь), в вопросе — вопрос, респондента и ответ только в `RESULT`.

### 6.3 MARKET — рынок прогнозов

**Настройки:** `question` (≤500), `outcome_a`, `outcome_b` (≤200, оба непустые и различаются), `seconds` (1..3600), `min_bet` (0..1e6), `max_bet` (≥ min, ≤1e6), `allow_change`, `show_pool`, `no_winners ∈ {NONE, RETURN, REWARD, PENALTY}` + `no_winners_amount` (0..1e6), `no_bets ∈ {NONE, REWARD, PENALTY}` + `no_bets_amount`, `image_id` (изображение мероприятия), `preset_outcome ∈ {0,1}` nullable, `video_id` nullable (требует `preset_outcome`). В `event_version_market_settings` нет колонки `seconds` — длительность берётся из `event_version_stages.seconds`.

**Раунд и фазы:** один раунд на этап (`question_id=NULL`): `PREPARING` (6 с, вопрос/изображение скрыты) → `OPEN` (ставки) → по дедлайну или `close-round` → `AWAIT_RESULT` (ставки закрыты, ведущий выбирает исход/запускает видео/раскрывает preset) → `RESULT`. В `AWAIT_RESULT` все игровые команды ставок отклоняются. `resolve`/`revealPreset`/`finishMarketVideo` сначала вызывают `settleDue`; если раунд уже `RESULT` с тем же исходом — возвращают `View` (идемпотентность), с другим — `409`; если не `AWAIT_RESULT` — `409` «Дождитесь закрытия ставок».

**API:**

| Метод и путь | Кто | Тело / заголовок | Назначение |
|---|---|---|---|
| `GET /api/lobby/{id}/game` | игрок | `X-Player-Token` | `View` с вопросом, двумя исходами (`options` позиции 0/1), личными ставками `betA/betB`, ревизиями, доступным балансом, статистикой (если `show_pool`), флагами preset/видео |
| `POST /api/lobby/{id}/game/bet` | игрок | `{ roundId, outcome: 0|1, amount ≥ 0, expectedRevision ≥ 0 }` | создать/изменить/снять ставку на исход |
| `POST /api/sessions/{id}/game/close-round` | ведущий | `{ roundId }` | закрыть приём ставок → `AWAIT_RESULT` (подтверждение на клиенте) |
| `POST /api/sessions/{id}/game/resolve` | ведущий | `{ roundId, option: 0|1 }` | зафиксировать исход и распределить банк (запрещён при заданном preset) |
| `POST /api/sessions/{id}/game/reveal-preset` | ведущий | `{ roundId }` | раскрыть заранее заданный исход (если нет видео; иначе `409` «Запустите видео…») |
| `POST /api/sessions/{id}/game/market/video/start` | ведущий | `{ roundId }` | запустить показ видео на общем экране (требует видео и preset; `INSERT game_market_reveals … ON CONFLICT DO NOTHING`) |
| `POST /api/sessions/{id}/game/market/video/finished` | ведущий (общий экран) | `{ roundId }` | подтвердить окончание видео и раскрыть preset; сервер проверяет `clock_timestamp() >= started_at + duration_ms - 1s`, иначе `409` «Видео ещё не завершено» |
| `POST /api/sessions/{id}/game/market/video/skip` | ведущий | `{ roundId }` | пропустить видео и раскрыть preset (подтверждение «Пропустить и раскрыть») |
| `GET /api/sessions/{id}/game/market/videos/{videoId}` | ведущий | JWT | поток MP4 из Garage для текущего раунда MARKET в `AWAIT_RESULT` после старта видео; иначе `404` |

**Ставки (`MarketMode.bet`):**
- `lockRunning(id)` → `player(id, token)` → `settleDue` → проверка текущего раунда (`round.id == roundId`, MARKET, `question_id == null`);
- параметры: `outcome ∈ {0,1}`, `amount ≥ 0`, `expectedRevision ≥ 0` (валидация DTO: `amount ≥ 0`, `expectedRevision ≥ 0`, `outcome 0..1`);
- читается существующая ставка `(round, player, outcome)` (по умолчанию `amount=0, revision=0`); если `previous == amount` → возврат `View` (идемпотентный повтор без проверки фазы/ревизии — тест подтверждает, что после закрытия ставок повтор с тем же телом возвращает `AWAIT_RESULT`);
- если `previous.revision != expectedRevision` → `409` «Ставка изменилась. Проверьте сумму и повторите» (оптимистическая ревизия);
- требуется `phase == OPEN` и `dbNow() < deadline`; если ревизия уже >0 и `allow_change == false` → `409` «Изменение ставки отключено»;
- `amount > 0` должно быть `≥ min_bet`; сумма по обоим исходам (зарезервировано) не может превышать баланс: `amount > balance - otherOutcomeAmount` → `409` «Недостаточно баллов для ставки». `max_bet` хранится и возвращается в DTO/UI, но в серверной проверке верхней границей служит доступный баланс (комментарий в коде);
- `INSERT … (revision=1) ON CONFLICT (round_id, player_id, outcome) DO UPDATE SET amount=excluded.amount, revision=game_market_bets.revision+1`;
- можно ставить на оба исхода одновременно (две строки); `amount=0` снимает ставку (если `allow_change`); в `View` `availableBalance = balance - betA - betB` (в `RESULT` — просто баланс);
- резервирование полного баланса: пока раунд не `RESULT`, ручная корректировка не может уменьшить баланс ниже суммы ставок игрока (`PlayService.reserved`).

**Расчёт (`MarketMode.settleMarket` → `EconomyRules.market`):**
- берутся все ставки раунда с `amount > 0` (только строки; игроки без ставок получают 0, если не срабатывает политика);
- `players` — `repository.playerIds(session)` (все игроки сессии с `kicked_at IS NULL`, включая `left_at`), для каждого инициализируется изменение 0;
- проверки: исход 0/1, суммы политик ≥0, нет дублей `(player, outcome)`, каждая ставка >0; `pot = Σ amount`; из изменения игрока вычитается его ставка (`-amount`); считается `winningTotal = Σ amount` по выигравшему исходу;
- **нет ставок (`bets.isEmpty()`):** применяется политика `no_bets` ко всем игрокам: `NONE` — 0; `REWARD` — `+no_bets_amount` каждому; `PENALTY` — `-no_bets_amount` каждому;
- **на выигравший исход никто не поставил (`winningTotal == 0`):** `no_winners = RETURN` → изменения всех игроков обнуляются (ставки возвращаются); иначе применяется политика `no_winners` к уже списанным ставкам: `NONE` — ставки теряются (изменение = `-ставка`), `REWARD` — к изменению каждого игрока прибавляется `no_winners_amount`, `PENALTY` — вычитается `no_winners_amount` (то есть фиксированная сумма поверх проигранных ставок, а не замена);
- **есть победители:** банк `pot` полностью распределяется между победителями пропорционально их ставкам: `payout = floor(pot * bet / winningTotal)`; остаток `pot - Σ payout` раздаётся по +1 в порядке убывания дробного остатка (`product % winningTotal`), при равенстве — по строковому UUID игрока (`UUID` comparable); к изменению победителя прибавляется `payout (+1)`, итоговое изменение = выплата минус все его ставки (включая проигрышные). Арифметика через `Math.*Exact`/`long`; при переполнении — исключение (транзакция откатывается);
- для каждого игрока `changes` записывается в ledger `kind='MARKET'` (включая 0-изменения — `ON CONFLICT DO NOTHING`; уникальный индекс `(round_id, player_id, kind)` гарантирует один расчёт);
- `DynamicBalance.draw` (бросок лидера; сами положительные выплаты рынка модификаторами рангов не масштабируются); `phase='RESULT'`, `result=outcome`, `result_at=now`.
- После `RESULT` в `View` `correctOption = result`, `correctOptions` содержит позицию выигравшего исхода, `availableBalance` снова равен полному балансу (ставки уже учтены в ledger), `marketStats` — по-прежнему агрегаты ставок.

**Preset outcome и видео раскрытия:**
- Если в настройках этапа задан `preset_outcome`, `resolve` запрещён (`409` «Исход задан заранее: используйте раскрытие результата»). До `RESULT` сам исход не раскрывается ни игрокам, ни ведущему в DTO (только флаг `presetOutcomeEnabled=true`).
- Без видео: ведущий в `AWAIT_RESULT` видит кнопку «Раскрыть заданный исход», подтверждает («Раскрыть заданный исход и начислить баллы? Результат нельзя изменить.») → `reveal-preset` → `settleMarket`.
- С видео (`video_id` + `preset_outcome` обязательны вместе): ведущий видит «Показать видео на презентации» (`video/start`) и «Раскрыть исход без видео» (`video/skip`, подтверждение). После старта `game_market_reveals.started_at` фиксируется; все клиенты видят `marketVideoStarted=true`; общий экран (только `player == null`) получает `marketVideoId`, скачивает MP4 с host-JWT и проигрывает; по событию `ended` вызывает `market/video/finished`, сервер проверяет, что прошло не меньше `duration_ms - 1000 мс`, и раскрывает preset; при ошибке загрузки/воспроизведения ведущий может повторить или пропустить. Игроки не получают ссылку/поток видео.
- Повторный `startMarketVideo` после старта идемпотентен (`ON CONFLICT DO NOTHING`); повторный `finish`/`skip` после `RESULT` возвращает `View`; `resolve`/`reveal` после `RESULT` — `View` при совпадающем исходе.

```mermaid
sequenceDiagram
    autonumber
    participant P as Игрок
    participant H as Ведущий
    participant D as Общий экран
    participant S as PlayService/MarketMode
    participant PG as PostgreSQL
    participant G as Garage

    H->>S: start (сценарий: MARKET)
    S->>PG: PREPARING, открытие now+6, дедлайн opens+seconds
    loop поллинг
        P->>S: GET /api/lobby/{id}/game
        S-->>P: View (PREPARING: вопрос скрыт)
    end
    S->>PG: PREPARING -> OPEN (opened_at <= now)
    P->>S: POST /game/bet {roundId,outcome,amount,expectedRevision}
    S->>PG: SELECT game_sessions FOR UPDATE; upsert game_market_bets (revision+1)
    S-->>P: View (ставка принята, availableBalance уменьшен)
    H->>S: POST /game/close-round {roundId} (или дедлайн)
    S->>PG: phase = AWAIT_RESULT
    alt preset + video
        H->>S: POST /market/video/start
        S->>PG: INSERT game_market_reveals
        D->>S: GET /sessions/{id}/game (видит marketVideoId)
        D->>S: GET /market/videos/{videoId}
        S->>G: GetObject events/{eventId}/videos/{videoId}.mp4
        S-->>D: video/mp4 (no-store)
        D->>S: POST /market/video/finished (после ended)
        S->>PG: проверка duration_ms - 1s; settleMarket
    else preset без видео
        H->>S: POST /game/reveal-preset
        S->>PG: settleMarket(preset)
    else обычный рынок
        H->>S: POST /game/resolve {option}
        S->>PG: EconomyRules.market -> ledger MARKET; draw; RESULT
    end
    S-->>H: View (RESULT, correctOption)
    H->>S: POST /game/next {roundId}
```

**UI:** `GamePanel.vue`: вопрос и два исхода; для игрока — два поля ставки с кнопкой «Поставить», максимум = `availableBalance + своя ставка на этот исход`, при `!allowChange` поле блокируется после первой ставки; показ `availableBalance`, `MarketScale` (распределение игроков по количеству и процентам и объём ставок) если `marketStats` есть; ведущему — кнопки «Выбрать исход» (по одному на исход, подтверждение «Зафиксировать исход …? Расчёт изменить нельзя.»), «Раскрыть заданный исход», «Показать видео на презентации» / «Раскрыть исход без видео»; в `AWAIT_RESULT` игрок видит «Ставки закрыты. Ожидаем решение ведущего.» или «…Видео показывается на экране презентации.». В `RESULT` — плашка «Исход определён», победивший исход с ✓, изображение события, рейтинг с изменениями. Общий экран показывает вопрос, исходы, `MarketScale` (при `visibleToPlayers`), видео `MarketRevealVideo` (если запущено), ответ/исход и рейтинг после раскрытия.

### 6.4 AUCTION — аукцион

**Настройки:** `seconds` (1..3600 — длительность TIMED), `minimum_step` (1..1e6), `extension_seconds` (0..3600), `close_mode ∈ {TIMED, HOST}` (по умолчанию TIMED), `step_type ∈ {LINEAR, EXPONENTIAL}` (по умолчанию LINEAR), `dispute_method` — только `HIGHEST_BID`, `no_bid_action` — только `SKIP` (оба зафиксированы CHECK-ограничениями), `lots` 1..100: `id`, `title` (≤200, непустой), `description` (≤5000), `reward` (≤2000, непустой), `start_price` 0..1e9, `imageId` nullable (изображение мероприятия).

**Раунд лота:** на каждый лот создаётся отдельный `game_rounds` + `game_auction_rounds(round_id, stage_id, lot_id)`. `openAuction`: `PREPARING`, `opened_at = now+6`, `deadline = TIMED ? opens + seconds : NULL` (у HOST — `NULL`, торги только по команде ведущего). По истечении 6 с `PREPARING → OPEN`. TIMED закрывается автоматически в `settleDue`/планировщике при `deadline <= now`, HOST — только `POST /api/sessions/{id}/game/auction/close`. Общий `close-round` для AUCTION запрещён (`409` «Завершите торги в панели аукциона»). После `RESULT` ведущий нажимает «Далее» (`next`): если в этапе есть следующий по `position` лот, ещё не встречавшийся в `game_auction_rounds` этой сессии, открывается новый раунд; иначе — следующий этап или `FINISHED`.

**Правила ставок:**
- Первая ставка может быть равна `start_price`; каждая следующая должна быть не меньше текущей максимальной + шаг (`AuctionRules.minimumBid`). Шаг:
  - `LINEAR`: всегда `minimum_step`;
  - `EXPONENTIAL`: `minimum_step` для первой надбавки (после 1 принятой ставки), затем удваивается после каждой следующей принятой ставки (`minimum_step`, `2×`, `4×`, … — `step(acceptedBids, ...)`, `doublings = max(0, acceptedBids - 1)`), с защитой от переполнения `long` (возврат `Long.MAX_VALUE`).
- Ставка не может превышать текущий баланс игрока (`amount > balance` → `409` «Недостаточно баллов для ставки»). Баланс не списывается в момент ставки; резервируется только **текущая лидирующая ставка игрока**: `PlayService.reserved` для AUCTION возвращает сумму верхней активной ставки, если она принадлежит этому игроку. Поэтому ручная корректировка не может опустить баланс лидера ниже его ставки; если игрока перебили, его прежняя ставка больше не резерв.
- Игрок может повышать собственную ставку (новая строка с большей суммой). `myBid` в `AuctionState` — максимальная ставка игрока в раунде (не обязательно текущая лидирующая).
- Продление (`AuctionRules.extendedDeadline`): только для `TIMED` и `extension_seconds > 0`; если ставка принята в последнем окне `extension_seconds` (то есть `now + extension >= deadline`), дедлайн переносится на `now + extension_seconds` (целое окно от момента ставки, не добавка к прежнему дедлайну); ранние ставки дедлайн не двигают. Принятая ставка и новый дедлайн сохраняются в одной транзакции.
- Активные ставки (`activeBids`): join с `session_players`, только `left_at IS NULL AND kicked_at IS NULL`; сортировка `amount DESC, accepted_at ASC, id ASC`. Победитель — первая строка (наибольшая сумма; при равенстве — более ранняя по времени/`id`, хотя правило минимального шага обычно исключает равенства).

**API:**

| Метод и путь | Кто | Тело / заголовок | Назначение |
|---|---|---|---|
| `GET /api/sessions/{id}/game/auction` | ведущий | JWT | `AuctionState`: лот (название, описание, награда, стартовая цена, изображение), текущая ставка, лидер, `minimumBid`, `opensAt`, `deadline`, `closeMode`, победитель, список всех активных ставок, `serverNow` |
| `GET /api/lobby/{id}/game/auction` | игрок | `X-Player-Token` | `AuctionState` с `viewerId`, `myBid`, `balance`, `bids=[]` |
| `POST /api/lobby/{id}/game/auction/bid` | игрок | `{ roundId, commandId, amount ≥ 0 }` | ставка; `commandId` — UUID идемпотентности |
| `POST /api/sessions/{id}/game/auction/close` | ведущий | `{ roundId }` | закрыть торги (и для TIMED, и для HOST; подтверждение на клиенте) |

**Идемпотентность и гонки (`auctionBid`):** `lockRunning` (блокировка строки сессии) → `player` → поиск существующей ставки по `id = commandId`: если найдена — должны совпасть `session_id`, `round_id`, `player_id`, `amount`, иначе `409` «Идентификатор ставки уже использован»; при совпадении возвращается `AuctionState` (тест проверяет, что повтор не добавляет строку). Затем `settleDue`, проверка текущего раунда (`roundId`, AUCTION, `phase OPEN`), для TIMED — `now < deadline`, вычисление `minimumBid`/`balance`, вставка `game_auction_bids(id=commandId, round_id, player_id, amount)` (PK `id`; одновременная ставка с тем же id получит конфликт PK/транзакцию), продление дедлайна. Между двумя разными игроками гонка сериализуется блокировкой сессии: обе ставки последовательно проверяются на актуальный `minimumBid`, поэтому вторая с недостаточной суммой получит `409`.

**Закрытие и победитель (`closeAuctionRound`):** выбирается верхняя активная ставка; если ставок нет — лот пропускается (`RESULT`, победителя нет, баллы ни с кого не списаны, `no_bid_action=SKIP`). Если победитель есть: проверяется `balance >= winning_bid` (иначе `409` «У победителя недостаточно баллов для оплаты лота» — например, если баланс изменён внештатно; ручные корректировки ниже резерва запрещены), в ledger пишется `kind='AUCTION', amount = -winning_bid`, в `game_auction_rounds` — `winner_id`, `winning_bid`; `phase='RESULT'`, `result_at=now`. Награда/эффект лота (`reward`) — текстовая информация для ведущего, автоматического применения эффекта к балансу/состоянию нет. Повторное закрытие после `RESULT` возвращает состояние без повторного списания (проверка `phase == RESULT` в `auctionClose`; в `settleDue` — только `phase OPEN`; уникальность подкреплена блокировкой сессии).

**UI:** `AuctionPanel.vue`: карточка лота с изображением (через игровой image-эндпоинт, доступно уже в `PREPARING`), таймер (`PREPARING`: «торги откроются через N сек.», `TIMED OPEN`: «До завершения…», иначе «Время вышло. Ожидаем подтверждения сервера»), стартовая цена/текущая ставка/лидер; у игрока — баланс, минимум, своя ставка, статус «Вы лидируете» / «Вашу ставку перебили», поле суммы с кнопкой «Минимум» и «Сделать ставку»/«Повторить ставку»; pending-ставка (`{roundId, commandId, amount}`) хранится в `sessionStorage` (`67cards:pending-auction-bid:<sessionId>`), при ошибке 4xx (кроме 408/429) сбрасывается, при сетевой/5xx сохраняется для точного повтора; при подтверждении по `myBid >= amount` очищается. Ведущий видит список принятых ставок, кнопку «Завершить торги» с подтверждением (текст зависит от наличия лидера: «Завершить и списать» / «Пропустить лот»). В `RESULT` — победитель, оплачено, награда, у игрока — «Вы победили»/«Ваша ставка не победила». Общий экран показывает лот, описание, изображение, текущую ставку/лидера, победителя. `GamePanel` в `RESULT` AUCTION показывает кнопку «Далее» ведущему.

### 6.5 CASE — кейс

**Настройки:** `launchMode ∈ {AUTO, HOST}` (по умолчанию AUTO); `sectors` 1..50:
- `id` UUID (в черновике), `title` 1..200, `weight` 0..1e6 (нулевой вес допустим, сумма весов должна быть > 0);
- `kind='POINTS'`: `amount` от -1 000 000 000 до 1 000 000 000 (знаковый), `minPercent`/`maxPercent` должны быть `null`;
- `kind='PERCENT'`: `amount=null`, `minPercent`/`maxPercent` от -100 до 1000, `minPercent ≤ maxPercent`.

**Публикация:** `checkCase` повторно валидирует настройки; в `event_version_case_sectors` секторы копируются с **новыми UUID** (идентификаторы черновика не сохраняются), на этап создаётся `event_version_case_settings(stage_id, launch_mode)`. `event_version_stages` для CASE: `seconds=60`, `points=0` (технические значения CHECK; реальное время задаёт логика кейса).

**Раунд и фазы (`CaseMode.openCase`):**
- `AUTO`: `game_rounds` создаётся в `PREPARING` с `opened_at = now + 6s`, `deadline = opened_at`; когда `opened_at` наступает, `settleDue` для CASE в `PREPARING` сразу вызывает `settleCase` → `RESULT` (фаза `OPEN` не используется).
- `HOST`: раунд сразу создаётся в `AWAIT_RESULT` с `opened_at = now`, `deadline = now`; броска нет, пока ведущий не вызовет `POST /api/sessions/{id}/game/case/spin { roundId }` (кнопка «Запустить кейс», подтверждение «Каждый игрок получит свой случайный сектор…»). В `AUTO` вызов `spin` → `409` «Кейс запускается автоматически»; в `HOST` до `AWAIT_RESULT` или после `RESULT` — соответствующие `409`/повтор состояния.
- В обоих случаях при создании раунда сохраняется снимок рангов (`rankingSnapshots.snapshot`).

**Серверный бросок (`settleCase`):**
1. Читает секторы этапа (`ORDER BY position`), считает `total = Σ weight`; пустой список или `total ≤ 0` → `IllegalStateException` (транзакция откатывается).
2. Для каждого **активного** игрока (`activePlayerIds`: `kicked_at IS NULL AND left_at IS NULL`, порядок по `seat`):
   - `CaseRules.pick(CASE_RANDOM.nextLong(total), weights)` — случайное число `SecureRandom` в `[0, total)`, выбор сектора по кумулятивным весам (`draw -= weight; if draw < 0 → index`); вес 0 не выбирается;
   - `POINTS`: `base = amount`;
   - `PERCENT`: `percent = minPercent + CASE_RANDOM.nextInt(maxPercent - minPercent + 1)` (равномерно, включая границы), `base = CaseRules.percentDelta(balance, percent) = balance * percent / 100` с усечением к нулю (`BigInteger`, как целочисленное деление в Java);
   - `change = DynamicBalance.reward(session, round, player, base)` — положительные значения масштабируются штрафом/бонусом позиции, отрицательные и ноль не меняются;
   - `INSERT INTO game_case_results(round_id, player_id, sector_id, percent, base_amount, amount=change) ON CONFLICT DO NOTHING`; если вставка произошла (`inserted == 1`), в ledger пишется `kind='CASE', amount=change` (защита от повторного начисления при повторном вызове).
3. `DynamicBalance.draw(session, round)` — бросок кубика лидера.
4. `phase='RESULT'`, `result_at=clock_timestamp()`; поле `result` раунда не заполняется (результаты индивидуальны и лежат в `game_case_results`).

Бросок каждого игрока независим (у всех разные секторы/проценты в одном раунде). Результат сохраняется в БД до того, как станет виден клиентам: `CaseState` отдаёт данные только при `phase == RESULT`.

**API и видимость:**

| Метод и путь | Кто | Тело / заголовок | Ответ |
|---|---|---|---|
| `GET /api/sessions/{id}/game/case` | ведущий | JWT | `CaseState`: `roundId`, `phase`, `launchMode`, `stageTitle`, `sectors` (возможные секторы), `results` — все результаты после `RESULT`, `myResult=null`, `opensAt`, `serverNow` |
| `GET /api/lobby/{id}/game/case` | игрок | `X-Player-Token` | `CaseState` с `results=[]` и `myResult` — только собственный результат после `RESULT`; `sectors` доступны всем (это описание призов, не результат) |
| `POST /api/sessions/{id}/game/case/spin` | ведущий | `{ roundId }` | только `launchMode=HOST` и `phase=AWAIT_RESULT`; запускает `settleCase`, возвращает `CaseState` |

`CaseResult`: `playerId, playerName, playerAvatar, sectorId, sectorTitle, kind, amount, minPercent, maxPercent, percent, baseAmount, change, balance` (`balance` — текущий баланс после раунда). В `CaseState.results` порядок по месту игрока (`seat`). `PlayViewReader` для типа CASE возвращает `View` с фазой, заголовком этапа, `opensAt`, `deadline=null`, рейтингом (изменения только в `RESULT`).

**Анимация:** `SkinReel.vue` строит ленту из 31 ячейки (`caseReelStrip`): 30 декоративных ячеек циклически повторяют секторы с весом > 0, а на фиксированной позиции `CASE_REEL_WINNER_INDEX = 24` подставляется **сохранённый сервером** `sectorId` (первого результата у ведущего/экрана или `myResult` у игрока). Переход `transform` длится `CASE_REEL_DURATION_MS = 4200` мс (`cubic-bezier(0.12, 0.68, 0.12, 1)`); если у игрока нет результата (например, он не был активен) или включён `prefers-reduced-motion`, результат показывается сразу. Пока идёт лента, `GamePanel` держит `caseRevealed=false` и скрывает итоги раунда/перестановку рейтинга (`revealPending`); после `revealed` показывает все изменения и баланс. Изображения скинов — спрайт `frontend/app/assets/case/skins-sprite.png` (при ошибке загрузки — заглушка «?»). `CaseBox.vue` — отдельный декоративный компонент коробки; в текущих `GamePanel`/`CasePanel`/`display.vue` не импортируется.

**UI:** `CasePanel.vue` (поллинг 1 с): до `RESULT` — лента в ожидании, для HOST у ведущего кнопка «Запустить кейс» с подтверждением, для AUTO — обратный отсчёт по `opensAt`, список возможных секторов с эффектами (`+N баллов` / `min…max% от баланса`); в `RESULT` — лента, затем результаты: у ведущего/экрана все игроки с сектором, эффектом, изменением (с пометкой «с учётом модификатора», если `change != baseAmount`) и балансом; у игрока — только его сектор, эффект и изменение. Общий экран показывает ленту (подпись «Лента игрока: <имя>» для первого результата) и после 4.2 с — сетку результатов всех игроков. После `RESULT` ведущий нажимает «Далее» в `GamePanel`.

### 6.6 ROULETTE — рулетка

**Настройки:** `seconds` (1..3600), `min_bet` (1..1e6), `max_bet` (≥ min_bet, ≤1e6), `weights` — ровно 37 целых весов 0..1e6 для чисел 0..36 (сумма > 0), `multipliers` — ровно 5 значений `BigDecimal` (0..1000, до 2 знаков) в порядке `NUMBER`, `RED`, `BLACK`, `EVEN`, `ODD`. `RouletteSettings` нормализует `multipliers` (`stripTrailingZeros`). В БД: `event_version_roulette_sectors(stage_id, number, weight)`, `event_version_roulette_multipliers(stage_id, kind, multiplier numeric(8,2))`, `event_version_roulette_settings(stage_id, min_bet, max_bet)`; длительность — в `event_version_stages.seconds`. Валидация `GameService.checkStages`: 37 весов, 5 коэффициентов, `minBet ≥ 1`, `maxBet ≥ minBet`, сумма весов ≠ 0.

**Раунд и фазы:** один раунд на этап: `PREPARING` (6 с) → `OPEN` (приём ставок) → по `deadline` или `close-round` ведущего → `RESULT` с числом `result` (0..36) и расчётом. `settleDue`: `PREPARING→OPEN` по `opened_at`; ROULETTE в `OPEN` при `forced` (close-round) или `now >= deadline` → `settleRoulette`; также чтения `rouletteHost/rouletteGuest` вызывают `settleDue` и завершают просроченный раунд. Планировщик закрывает по дедлайну. `closeRound` для ROULETTE разрешён (в отличие от AUCTION), на клиенте — кнопка «Завершить приём ставок» с подтверждением «Закрыть ставки и запустить рулетку?…», затем `refresh`.

**Типы ставок и выплаты:**
- `NUMBER` — на конкретное число `number` 0..36; выигрыш при `number == result`; коэффициент `multipliers.NUMBER` (например, 36 в демо-настройках);
- `RED` — красные числа `{1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36}`; выигрыш при попадании в это множество (0 проигрывает);
- `BLACK` — чёрные: `result != 0 && !RED_NUMBERS.contains(result)`;
- `EVEN` — чётные: `result != 0 && result % 2 == 0` (0 не выигрывает);
- `ODD` — нечётные: `result % 2 == 1` (0 не выигрывает).
Выплата по выигрышной ставке: `floor(amount * multiplier)` (округление вниз, `BigDecimal.setScale(0, FLOOR)`), итоговое изменение = выплата − сумма ставки; проигрышная ставка даёт изменение `-amount`. Ставка может иметь коэффициент 0 → выигрыш 0 (изменение `-amount`).

**Приём ставки (`rouletteBet`):**
- `lockRunning` → `player` → `settleDue` → проверка текущего раунда (`roundId`, тип ROULETTE);
- идемпотентность по `commandId` (он же `id` ставки в `game_roulette_bets`): если ставка с таким `id` уже есть в этом раунде — должны совпасть `player_id`, `kind`, `number`, `amount`, тогда возвращается `RouletteState`; иначе `409` «Идентификатор ставки уже использован»; если `id` существует в другом раунде/без привязки — тот же `409`;
- требуется `phase == OPEN` и `dbNow() < deadline`; `kind ∈ {NUMBER, RED, BLACK, EVEN, ODD}`; для `NUMBER` обязателен `number 0..36`, для остальных `number` должен быть `null`; `amount ≥ min_bet` (валидация DTO: `@Min(1) @Max(1_000_000)`); `max_bet` хранится и показывается, но фактическая верхняя граница — свободный баланс (комментарий в коде; UI пишет «ставка от minBet до вашего баланса»);
- не более **100 ставок** на игрока в одном раунде (`409` «Достигнут предел ставок на этот раунд»);
- резервирование: сумма уже сделанных ставок игрока в раунде (`reserved`), `amount <= balance - reserved` (нельзя потратить один баланс дважды); в `PlayService.reserved` для ROULETTE резерв = сумма всех ставок игрока в раунде, поэтому ручная корректировка не может опустить баланс ниже резерва;
- защита от переполнения возможной выплаты: сумма по всем ставкам игрока `amount * multiplier` + новая `amount * multiplier` + текущий баланс должна быть ≤ `Long.MAX_VALUE` (проверка в `BigDecimal`), иначе `409` «Возможная выплата превышает допустимый баланс»; та же проверка повторяется при ручной корректировке в активной рулетке;
- `INSERT INTO game_roulette_bets(id, round_id, player_id, kind, number, amount) ON CONFLICT (id) DO NOTHING`; 0 вставленных строк → `409`; возвращается `RouletteState` игрока.

**Серверный результат (`settleRoulette`):**
1. Читает 37 весов по номеру (`ORDER BY number`), `total = Σ weight`; при неверном числе весов или `total ≤ 0` — `IllegalStateException` (транзакция откатывается).
2. `draw = ROULETTE_RANDOM.nextLong(total)` (`SecureRandom`), проходит по весам как по кумулятивным интервалам: вычитает вес, пока `draw < 0`; номер сектора = индекс (0..36). Вес 0 никогда не выпадает. Это серверный результат, сохраняемый в `game_rounds.result`.
3. Загружает множители по видам (`kind → multiplier`); все ставки раунда (`game_roulette_bets`) обрабатываются в `HashMap<UUID, Long> changes`, суммируя `Math.addExact` изменения по игроку (у игрока может быть много ставок, в т.ч. на разные исходы).
4. Для каждого игрока с изменениями — одна запись `kind='ROULETTE'` в ledger (`ON CONFLICT DO NOTHING`; уникальный частичный индекс `(round_id, player_id) WHERE kind='ROULETTE'`).
5. `DynamicBalance.draw(session, round)` — бросок лидера (положительные выигрыши рулетки модификаторами рангов не масштабируются).
6. `phase='RESULT'`, `result=winner`, `result_at=clock_timestamp()`.

**API:**

| Метод и путь | Кто | Тело / заголовок | Назначение |
|---|---|---|---|
| `GET /api/sessions/{id}/game/roulette` | ведущий | JWT | `RouletteState` (без личных полей, `bets=[]`) |
| `GET /api/lobby/{id}/game/roulette` | игрок | `X-Player-Token` | `RouletteState` с `availableBalance`, `change` (в `RESULT`), своими `bets` |
| `POST /api/lobby/{id}/game/roulette/bet` | игрок | `{ roundId, commandId, kind, number?, amount }` | ставка; `RouletteState` |
| `POST /api/sessions/{id}/game/close-round` | ведущий | `{ roundId }` | досрочно закрыть приём ставок и запустить расчёт (для ROULETTE разрешено) |

`RouletteState`: `roundId, phase, result (null до RESULT), minBet, maxBet, availableBalance (null у ведущего; у игрока баланс минус резерв, в RESULT — баланс), change (у игрока в RESULT — сумма записей ROULETTE за раунд, иначе null; у ведущего null), bets (свои ставки: id, kind, number, amount), deadline, serverNow`.

**Защита от гонок/повторов:** блокировка сессии сериализует одновременные ставки, поэтому два параллельных запроса с разными `commandId` не могут дважды занять один баланс (тест `rouletteConcurrentBetsCannotSpendSameBalanceTwice`); повтор с тем же `commandId` возвращает состояние без второй строки; при закрытии раунда последующие ставки отклоняются проверкой `phase OPEN`; расчёт единственный — переход в `RESULT` под блокировкой и уникальный индекс ledger.

**UI и анимация:** `RoulettePanel.vue` (поллинг 1 с, локальный тикер 500 мс): `RouletteWheel` (Three.js-сцена из `vendored` `roulette-scene/roulette.js` + `studio.js`, WebGL2, вращение 5800 мс к сохранённому `result`; при отсутствии WebGL2 или `prefers-reduced-motion` — CSS-заглушка/мгновенный результат), сетка чисел 0..36 и кнопки «Красное», «Чёрное», «Чётное», «Нечётное», выбор суммы, кнопка «Поставить»; pending-ставка хранится в `sessionStorage` (`67cards:roulette:pending:<sessionId>`) с фиксированным `commandId`; при 4xx (кроме 408/429) pending сбрасывается, при 5xx/сети сохраняется для повтора («Повторить отправку»/«Проверить ставку»). После появления `result` панель 5.8 с показывает «Колесо вращается…», затем `resultRevealed=true` → подпись «Выпало: N · зеро/красное/чёрное», у игрока — итог `change` и баланс; `GamePanel` до этого скрывает рейтинг/изменения (`revealPending`). Ведущий видит кнопку «Завершить приём ставок» (подтверждение). Общий экран показывает колесо, статус «Приём ставок» / «Колесо вращается…» / «Выпало: …» и рейтинг после остановки.

---

## 7. Динамический баланс, кубик лидера, корректировки и финал

### 7.1 Модификаторы позиции (`DynamicBalance.reward`)

- Применяются только к **положительным** начислениям (`amount > 0`); отрицательные и ноль возвращаются без изменений.
- Настройки мероприятия (`event_dynamic_balance` → `event_version_dynamic_balance`): `enabled` (общий флаг), `leader_penalty[1..3]` (штраф 1-му, 2-му, 3-му месту, 0..100%, по умолчанию 15/10/5), `trailing_bonus[1..3]` (бонус последнему, предпоследнему, третьему с конца, 0..100%, по умолчанию 50/25/15). Всё лежит в `event_version_rank_modifiers` (позиции 1..3).
- Перед раундом сохраняется снимок рангов `game_round_rank_snapshot` (на момент старта раунда, до начислений): для каждого игрока с `kicked_at IS NULL` (включая `left_at`-игроков) считается сумма ledger за сессию; `leader_rank = 1 + число игроков с большим балансом`, `trailing_rank = 1 + число игроков с меньшим балансом` (равные балансы делят ранг, пропуски как в SQL `RANK`). Снимок берётся в `openNext` для общих `PREPARING`-раундов (QUIZ, MARKET, ROULETTE), в `CaseMode.openCase` и в `JeopardyMode.chooseJeopardy`. Для AUCTION снимок не нужен (наград нет).
- Формула при `enabled=true` и наличии снимка:
  `result = amount * (100 - leaderPenalty[leader_rank]) * (100 + trailingBonus[trailing_rank]) / 10000`,
  где при ранге > 3 соответствующий процент = 0 (LEFT JOIN + coalesce); вычисление через `BigInteger` с целочисленным делением (усечение). Если `enabled=false` или снимка нет — `amount` без изменений.
- Где применяется в текущем коде: **QUIZ** (верный и неверный ответ — для отрицательного формула не срабатывает), **JEOPARDY** (верный ответ; неверный — отрицательный штраф без множителя), **CASE** (положительный базовый эффект). В **MARKET**, **ROULETTE** и **AUCTION** `DynamicBalance.reward` не вызывается: выплаты рынка/рулетки/списание аукциона идут без штрафа лидеру и бонуса отстающим (при этом бросок кубика лидера для MARKET/ROULETTE выполняется). Это важное фактическое отличие от обобщённого описания в HANDBOOK.

### 7.2 Бросок кубика лидера (`DynamicBalance.draw`)

- Условие запуска: у версии включено `event_version_dynamic_balance.reduction_enabled` (флаг `enabled` при этом **не проверяется** — бросок может работать и без модификаторов рангов), `lead_threshold_percent` задан (CHECK требует его при `reduction_enabled`), `reduction_faces` 1..6 (по умолчанию 1).
- Считается после начисления раунда (в `QuizMode.settle`, `MarketMode.settleMarket`, `JeopardyMode.finishJeopardy` при завершении, `CaseMode.settleCase`, `RouletteMode.settleRoulette`; в `AuctionMode` не вызывается) и до перевода раунда в `RESULT`.
- Участники: все игроки сессии с `kicked_at IS NULL` (включая `left_at`), сортировка по балансу (сумма ledger) по убыванию, затем по `seat`; нужны минимум 2 игрока. Лидер `first` и второй `second`:
  - `second.balance > 0` (если второй ≤ 0 — броска нет);
  - `first.balance > second.balance` (при равенстве/ничьей — броска нет: «уникальный лидер»);
  - отрыв: `(first - second) * 100 > second * lead_threshold_percent` (строго больше; порог задаётся в процентах от баланса второго);
  - если в `game_leader_draws` уже есть запись для этого раунда — выход (идемпотентность).
- Бросок: `face = SecureRandom.nextInt(6) + 1` (1..6, всегда сохраняется в `game_leader_draws` вместе с `applied`, `balance_before`, `balance_after`), `applied = face <= reduction_faces`. То есть `reduction_faces` (1..6) задаёт верхнюю границу срабатывающих граней: при значении по умолчанию `1` баланс делится пополам при выпадении **1**, а не «6», как сформулировано в исходных требованиях (см. раздел 9). Если `applied`: `balance_after = balance_before / 2` (целочисленное деление), в ledger добавляется `kind='LEADER_DRAW', amount = balance_after - balance_before` (отрицательная запись; уникальный индекс `round_id WHERE kind='LEADER_DRAW'`). Если не `applied` — запись в ledger не добавляется, но строка броска есть, и клиенты видят баннер «выпало N из 6; баланс не изменился».
- На фронте (`GamePanel`/общий экран) баннер `leaderDraw` показывается только в фазе `RESULT` (и для `ROULETTE`/`CASE` — после окончания анимации колеса/ленты), с гранью кубика, именем/аватаром игрока и балансом до/после; анимация отключается при `prefers-reduced-motion`.

### 7.3 Ручные корректировки

API ведущего (`PlayService.adjust` / `adjustments`):

| Метод и путь | Тело | Правила |
|---|---|---|
| `POST /api/sessions/{id}/game/adjustments` | `{ commandId: uuid, playerId: uuid, amount: long ≠ 0, reason: string }` | только владелец, статус `RUNNING`; `amount` ±1..1 000 000 000; `reason` после `strip()` не пустой, ≤ 500; игрок должен существовать в сессии (`kicked_at IS NULL`); возвращает host `View` |
| `GET /api/sessions/{id}/game/adjustments` | — | журнал корректировок сессии: `{ id, playerId, playerName, playerAvatar, authorId, amount, reason, createdAt }` в порядке `created_at, id` |

логика `adjust`:
1. `hostLock` (блокировка строки сессии — сериализует с ставками и раундами);
2. проверка параметров; поиск существующей корректировки по `id = commandId`: если есть — должны совпасть `session_id`, `player_id`, `author_id`, `amount`, очищенная `reason`; при совпадении возвращается текущий `View` без повторного эффекта, при расхождении — `409` «Идентификатор действия уже использован»;
3. статус должен быть `RUNNING`;
4. `balance = SUM(ledger)`; новое значение `balance + amount` с проверкой переполнения (`Math.addExact`, иначе `409`);
5. **защита резервов**: `reserved(id, playerId, currentRound)`:
   - раунд отсутствует или `phase == RESULT` → 0;
   - ROULETTE → сумма ставок игрока в текущем раунде;
   - AUCTION → сумма верхней активной ставки раунда, если она принадлежит игроку;
   - иначе (MARKET и др.) → сумма ставок `game_market_bets` игрока в текущем раунде;
   если `reserved > 0` и новое значение `< reserved` → `409` «Нельзя уменьшить баланс ниже суммы действующих ставок»;
   для активной ROULETTE дополнительно проверяется, что `возможная выплата по ставкам игрока + новое значение ≤ Long.MAX_VALUE` (иначе `409`);
6. `INSERT game_manual_adjustments(id=commandId, …, author_id=host, amount, cleanReason)` и `INSERT game_score_entries(session_id, player_id, round_id = текущий раунд или NULL, kind='MANUAL', amount)` — обе записи в одной транзакции; при откате не остаётся ни одной; история не переписывается (исправление — новой корректировкой);
7. возвращает host `View` с обновлённым рейтингом.

Frontend (`GamePanel.vue`, только ведущий): раскрывающийся блок «Корректировка баллов»: выбор игрока из `game.scores`, сумма ± (целое, ±1e9), причина; «Проверить изменение» → подтверждение с текстом «Изменить баланс игрока …? Запись нельзя удалить; исправление вносится отдельной корректировкой.»; pending-запрос `{commandId, playerId, amount, reason}` хранится в `sessionStorage` (`67cards:pending-adjustment:<sessionId>`); при сетевой ошибке/5xx/таймауте команда не сбрасывается и кнопка меняется на «Подтвердить или повторить» (повтор с тем же `commandId`), при 409 — ошибка без повтора; «Журнал корректировок» подгружается лениво через `GET …/adjustments`.

### 7.4 Рейтинг и итоговый финал

- **Рейтинг** в `View.scores` (`PlayerScore { id, name, avatar, balance, change }`) строится в `PlayViewReader`: все игроки сессии с `kicked_at IS NULL` (включая `left_at`), `balance = SUM(game_score_entries.amount)`, `change = SUM(amount) FILTER (WHERE round_id = текущий)`, но только если текущий раунд в фазе `RESULT`, иначе 0. Сортировка: `balance DESC, seat ASC`. Ведущий и игроки видят одинаковый рейтинг; `left_at`-игроки остаются в таблице (место освобождается только для новых входов в лобби).
- **UI рейтинга:** `GamePanel` показывает секцию «Рейтинг» в фазе `RESULT` или при `status=FINISHED`: место, аватар, имя (при совпадении имён добавляется префикс `playerId` 8 символов), баланс и изменение с анимацией `AnimatedBalance`; при `revealPending` (ROULETTE/CASE до окончания анимации) показывается «досчитанный» баланс `balance - change` и сортировка по нему, без изменений. Общий экран показывает рейтинг в боковой колонке, изменения — в скобках; для `ROULETTE`/`CASE` — после `rouletteRevealed`/`caseRevealed`.
- **Финал:** когда `openNext` не находит следующих элементов, `game_sessions.status` становится `FINISHED`; `PlayViewReader` для `FINISHED` возвращает `View` без раунда, с итоговыми `scores` (включая `change` последнего `RESULT`-раунда, если он был в `RESULT`), `leaderDraw` последнего раунда, `serverNow`; вопрос/исход/изображение не отдаются. Отдельной таблицы финала или времени завершения нет — итог вычисляется из ledger при каждом чтении. На фронте `GamePanel` при `FINISHED` показывает «Игра завершена» и список победителей: все игроки с максимальным `balance` (ничья — несколько победителей); общий экран — крупный заголовок «Игра завершена» и рейтинг. `POST /api/sessions/{id}/game/next` после `FINISHED` возвращает тот же `View` (повтор безопасен).
- **Досрочное завершение:** ведущий может нажать «Завершить сессию досрочно» в любой момент `RUNNING` → `status='CLOSED'`; игроки теряют доступ (`410`), рейтинг остаётся доступен ведущему (host-`View` для `CLOSED`), дальнейшие команды невозможны. Это отдельное действие с подтверждением, не равное «Далее»/«Завершить раунд».

---

## 8. Навигация по коду (где что искать)

| Что искать | Где |
|---|---|
| Открытие/вход/выход/закрытие лобби, токен игрока | `engine/LobbyService.java`, `api/LobbyController.java`, `engine/LobbyJoinLimiter.java`, `model/LobbyModels.java` |
| Конструктор, черновики, публикация, валидация, импорт из MongoDB | `engine/GameService.java`, `engine/QuizQuestion.java`, `api/GameController.java`, `model/GameModels.java` |
| Старт, переходы, закрытие раунда, `settleDue`, `openNext`, `needsSettlement` | `engine/PlayService.java`, `persistence/PlayRepository.java` |
| Role-aware `View` | `engine/PlayViewReader.java`, `model/play/View.java`, `PlayerScore.java`, `Option.java`, `ImageRef.java`, `MarketStats.java`, `AutoAdvance.java`, `DynamicBalance.Draw` |
| Role-aware «Своя игра» | `engine/JeopardyViewReader.java`, `model/play/JeopardyState.java`, `BoardCategory.java`, `BoardQuestion.java` |
| Команды и расчёты режимов | `engine/modes/QuizMode.java`, `JeopardyMode.java`, `MarketMode.java`, `AuctionMode.java`, `CaseMode.java`, `RouletteMode.java` |
| Чистые правила/арифметика | `rules/EconomyRules.java` (quiz, market), `rules/AuctionRules.java` (minimumBid, step, extendedDeadline), `rules/CaseRules.java` (pick, percent, percentDelta) |
| «Готов» в «Своей игре» | `engine/JeopardyBuzzer.java` |
| Динамический баланс и кубик лидера | `engine/DynamicBalance.java`, `persistence/RankingSnapshotRepository.java`, `RankSnapshot.java`, `RankingPlayer.java` |
| Планировщик | `scheduling/PlayDeadlineScheduler.java` |
| Кэш опубликованных вопросов | `cache/PublishedQuestionCache.java` |
| HTTP-эндпоинты игры | `api/PlayController.java`, `api/LobbyController.java`, `api/GameController.java`, `api/GameImageController.java`, `api/MarketVideoController.java` |
| Изображения и видео | `media/ImageStorage.java`, `media/MarketVideoStorage.java`, `media/ImageController.java`, `media/GameImageController.java` |
| Схема БД | `backend/src/main/resources/db/migration/V1__baseline.sql` (`game_sessions`, `session_players`, `game_rounds`, `game_*`, `event_version_*`, `market_video_assets`) |
| Frontend: вход и лобби игрока | `frontend/app/pages/join.vue`, `frontend/app/components/lobby/LobbyPlayers.vue`, `useInviteUrl.ts` |
| Frontend: пульт ведущего | `frontend/app/pages/sessions/[id].vue`, `components/lobby/GamePanel.vue`, `AutoAdvanceSettings.vue`, `InviteQr.vue` |
| Frontend: панели режимов | `frontend/app/components/lobby/JeopardyPanel.vue`, `AuctionPanel.vue`, `CasePanel.vue`, `CaseBox.vue` (декоративный, не подключён), `SkinReel.vue`, `RoulettePanel.vue`, `RouletteWheel.vue`, `MarketScale.vue`, `MarketRevealVideo.vue`, `AnimatedBalance.vue` |
| Frontend: общий экран | `frontend/app/pages/sessions/[id]/display.vue`, `utils/content/case-reel.mjs`, `utils/content/jeopardy-board.mjs`, `utils/roulette-scene/*` |
| Тесты игрового движка | `backend/src/test/java/com/cards/modules/games/engine/Lobby*PostgresTest.java` (55 сценариев: лобби, режимы, подсчёт баллов), `EconomyRulesTest.java`, `AuctionRulesTest.java`, `CaseRulesTest.java`, `PublishedQuestionCacheTest.java`, `JeopardyOralQuestionTest.java`, `PlayRequestValidationTest.java` |

---

## 9. Известные ограничения и расхождения

| Область | Наблюдение (проверено по коду) |
|---|---|
| Транспорт | WebSocket/SSE отсутствуют; всё на REST-поллинге (1–3 с, панели 1–2 с, общий экран 1 с + режимные запросы). Нагрузка растёт линейно от числа экранов; `useApi` не имеет таймаута запроса |
| «Своя игра»: выбор вариантов | `PlayRepository.questionAnswerMode()` всегда возвращает `"MANUAL"`; `answer_mode=CHOICE` сохраняется, но не работает, `answerJeopardy` и `canAnswer` недостижимы. UI/контракт `jeopardy-session-contract.md` описывают `CHOICE`, что расходится с фактическим поведением |
| Принудительное закрытие раунда | `POST close-round` в `PREPARING` до наступления `opened_at` возвращает состояние без изменений (общий `settleDue` выходит раньше); после `opened_at` раунд сначала открывается, а затем `forced` применяется к нему: QUIZ/ROULETTE завершаются в `RESULT`, JEOPARDY/MARKET переходят в `AWAIT_RESULT`. Для AUCTION `close-round` всегда запрещён |
| Динамический баланс | `DynamicBalance.reward` применяется только в QUIZ, JEOPARDY (верный ответ) и CASE; выплаты MARKET, ROULETTE и списание AUCTION не масштабируются рангами. `DynamicBalance.draw` зависит только от `reduction_enabled` (не от `enabled`) и вызывается в QUIZ, MARKET, JEOPARDY (при завершении), CASE, ROULETTE, но не в AUCTION. Условие срабатывания кубика — `face <= reduction_faces` (при значении по умолчанию 1 — грань «1»), что расходится с формулировкой требований «выпало 6» |
| Рейтинг и `left_at`/`kicked_at` | `kicked_at` исключает игрока из рейтинга, снимков рангов, броска лидера и расчёта рынка; `left_at` исключает из активных действий (ответы/кейс/верхние ставки аукциона/очередь и голоса JEOPARDY/свободные места), но оставляет в рейтинге, снимках рангов и броске лидера. В лобби `left_at` освобождает место; аккаунт может повторно войти в `LOBBY`, но не в начавшуюся игру (`410`) |
| Лимиты ставок | `max_bet` для MARKET и ROULETTE хранится в настройках и возвращается в DTO/UI, но фактическим ограничением служит свободный баланс; `min_bet` проверяется |
| QUIZ: свободный ответ | В текущем коде викторина работает только с вариантами ответа (одиночный или множественный выбор); свободный ввод и оценка спорного ответа ведущим не реализованы, хотя описаны в требованиях/HANDBOOK |
| Завершение игры | Нет таблицы/снимка финала и времени завершения; `FINISHED` фиксирует факт исчерпания сценария, рейтинг каждый раз считается из ledger. Досрочное завершение ведущим — `CLOSED`, не `FINISHED` |
| Идемпотентность | Единого журнала команд (`game_commands`) нет: у MARKET — ревизия ставки без `commandId`, у QUIZ — естественный ключ ответа, у AUCTION/ROULETTE/ручных корректировок — `commandId` как PK, у JEOPARDY «Готов» — естественный ключ с возвратом квитанции. Для CASE/AUCTION нет частичных уникальных индексов ledger (защита — PK результатов/фаза раунда + блокировка сессии) |
| Планировщик | Авто-переход (`auto_advance_seconds`) работает только для QUIZ в `RESULT`; события «все ответили» в QUIZ и завершение голосования JEOPARDY `ALL` не входят в SQL планировщика и обрабатываются лениво при чтении/команде (`needsSettlement`). После `RESULT` остальных режимов нужен `next` ведущего |
| Аватары | `AvatarRegistry` — in-memory `ConcurrentHashMap`; после перезапуска backend аватары теряются (фронтенд подставляет запасной по id/имени). В БД аватар не хранится |
| Общий экран | Страница `/sessions/:id/display` требует JWT ведущего и использует host-эндпоинты; отдельного read-only токена/публичного доступа нет. Для JEOPARDY экран вызывает `display/jeopardy` (`host=false`), для остальных режимов — host-эндпоинты, но шаблон скрывает правильный ответ/исход до `RESULT` и `MarketScale` показывает только при `visibleToPlayers` |
| Документация | Старые материалы содержат ссылки на удалённый `docs/live-games-plan.md` и исторические планы (V2–V5, WSS, Redis-снимки, «финал в MongoDB»); `docs/ER/current-implementation.md` — снимок на 30 ноября 2026 года. Актуальные факты — в этом разделе и `03-data-storage.md` |
| Безопасность/эксплуатация | Общий лимитер входа (`LobbyJoinLimiter`) хранится в памяти процесса и не учитывает прокси; токены игроков не имеют срока действия (живут, пока игрок не kicked/left и сессия существует); `X-Player-Token` передаётся в заголовке, как и задумано, и не должен попадать в логи; секреты/ключи Garage и JWT задаются только через `credentials.env` и здесь не приводятся |

---

## Связанные разделы

- [01. Продукт и контекст](./01-product-and-context.md)
- [02. Backend](./02-backend.md)
- [03. Хранилища данных](./03-data-storage.md)
- [05. Frontend](./05-frontend.md)
- [06. API и безопасность](./06-api-and-security.md)
- [07. Деплой и эксплуатация](./07-deployment-and-ops.md)
- [08. Тестирование](./08-testing.md)
- [09. Архитектурные решения](./09-decisions.md)
- [10. Риски и развитие](./10-risks-and-roadmap.md)
- [README раздела](./README.md)
