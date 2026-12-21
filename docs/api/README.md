# REST API 67 Cards

Документ даёт обзор HTTP API backend: базовый адрес, аутентификацию, формат ошибок,
идемпотентность и навигацию по группам маршрутов. Полный машинночитаемый контракт —
[OpenAPI-снимок](../../docs-portal/snapshots/0.0.1/openapi.json), сгенерированные
страницы портала — в разделе **REST API** (`docs-portal/docs/api/`).

## Где смотреть интерактивную документацию

- Swagger UI локального backend: <http://127.0.0.1:16768/swagger-ui/index.html>.
- Спецификация OpenAPI JSON: <http://127.0.0.1:16768/v3/api-docs>.
- Портал документации: `make docs-serve`, раздел **REST API** на
  <http://127.0.0.1:4173/>.

Swagger UI и `/v3/api-docs/**` открыты в `SecurityConfig` без JWT. Это удобно для
локальной разработки; для production ограничение доступа или отключение springdoc
остаётся отдельным решением по развёртыванию.

## Базовый адрес и формат

- Все маршруты начинаются с `/api`; префикса `/api/v1` в коде нет.
- Локально backend доступен на `http://127.0.0.1:16768`, внутри Docker Compose — на
  `http://spring-app:8080`. Фронтенд на `127.0.0.1:3000` проксирует `/api/**` на
  backend.
- JSON-запросы и ответы — `application/json`; загрузка файлов — `multipart/form-data`
  с частью `file`; изображения отдаются как `image/webp`, видео — как `video/mp4`.
- Идентификаторы мероприятий, сессий, раундов, команд и медиа — `UUID`;
  идентификаторы коллекций, карточек и категорий — строковые идентификаторы MongoDB.
- Время передаётся в ISO-8601 (`Instant`). Серверное время в игровых снимках —
  `serverNow`.

## Аутентификация и авторизация

| Контекст | Способ | Где применяется |
|---|---|---|
| Аккаунт автора/ведущего | `Authorization: Bearer <access JWT>` | `/api/users/me`, `/api/decks/**`, `/api/events/**`, `/api/sessions/**`, хозяйственные `/api/lobby/**`, загрузка медиа |
| Игрок в лобби и игре | `X-Player-Token: <token>` | публичные `/api/lobby/{id}/game/**` и `/api/lobby/{id}/game/images/{imageId}`; для входа также нужны `X-Join-Request-Id` и `X-Join-Request-Secret` |
| Публичные маршруты | без JWT | `/api/auth/**`, `POST /api/lobby/join`, `GET /api/lobby/{id}`, `POST /api/lobby/{id}/leave`, гостевые игровые маршруты (доступ всё равно проверяется по `X-Player-Token`) |

Access-JWT живёт по умолчанию 15 минут и не отзывается до истечения срока.
Refresh-токен непрозрачный, ротируется при `POST /api/auth/refresh`; повторное
предъявление использованного токена отзывает всю семью. Подробности — в
[06. API и безопасность](../architecture/06-api-and-security.md#622-аккаунт-jwt-access--refresh-токены).

Правила владения: чужое мероприятие или чужая сессия обычно возвращают `404`, чтобы
не раскрывать существование объекта; чужую приватную колоду при чтении или запись в
чужую колоду — `403`. Роль `ADMIN` в текущем коде не даёт отдельных маршрутов.

## Ошибки

Доменные ошибки возвращают JSON-тело `ErrorResponse`:

```json
{ "message": "текст ошибки" }
```

| Код | Типичные ситуации |
|---|---|
| `400` | нарушение Bean Validation (`MethodArgumentNotValidException`), ручная валидация профиля (`InvalidProfile`), некорректный JSON |
| `401` | неверные учётные данные, недействительный или истёкший refresh-токен, отсутствующий/невалидный JWT или токен игрока |
| `403` | нет прав на чтение приватной колоды или на запись в чужую колоду |
| `404` | объект не найден или принадлежит другому владельцу |
| `409` | доменные конфликты `IllegalArgumentException`: занятый email, конфликт ревизий/состояния, нарушение правил механики |
| `410` | лобби истекло, игрок исключён или покинул комнату, игра закрыта |
| `413` | превышен лимит размера загружаемого изображения или видео |
| `429` | превышен лимит `LobbyJoinLimiter` для входа в лобби/сессию; `Retry-After: 60` |
| `503` | не удалось выделить код новой комнаты |

Ошибки Spring Security на защищённых маршрутах могут возвращаться фильтром до
контроллера и не обязаны иметь тело `ErrorResponse`.

## Идемпотентность, ревизии и кэш

- Игровые команды изменения состояния по возможности принимают `commandId` или
  `expectedRevision`/`roundId`; повтор с тем же ключом не должен повторно менять
  баланс или создавать дубль.
- Вход в лобби идемпотентен по заголовкам `X-Join-Request-Id` и
  `X-Join-Request-Secret`.
- Черновик мероприятия сохраняется с номером `revision`; конфликт ревизий возвращает
  `409`.
- Игровые снимки, лобби, `/api/users/me`, изображения и видео отдаются с
  `Cache-Control: no-store`. Остальные ответы явного `Cache-Control` не выставляют.

## Группы маршрутов

| Группа | Тег OpenAPI | Основные пути | Контроллер |
|---|---|---|---|
| Аутентификация | `Аутентификация` | `/api/auth/**` | `AuthController` |
| Профиль | `Профиль` | `/api/users/me` | `UserController`, `ProfileController` |
| Колоды | `Колоды` | `/api/decks`, `/api/decks/{deckId}` | `DeckController` |
| Категории | `Карточки и категории` | `/api/decks/{deckId}/categories/**` | `DeckCategoryController` |
| Карточки | `Карточки и категории` | `/api/decks/{deckId}/cards/**` | `CardController` |
| Медиа | `Медиа` | `/api/decks/{deckId}/images/**`, `/api/events/{eventId}/images/**`, `/api/events/{eventId}/market-videos`, `/api/sessions/{id}/game/market/videos/**`, `/api/lobby/{id}/game/images/**` | `ImageController`, `MarketVideoController`, `GameImageController` |
| Мероприятия | `Игры и события` | `/api/events`, `/api/events/{id}`, `/api/events/{id}/publish` | `GameController` |
| Лобби и сессии | `Лобби и сессии`, `Ход игры (ведущий)`, `Ход игры (игрок)` | `/api/events/{eventId}/sessions`, `/api/sessions/**`, `/api/lobby/**` | `LobbyController`, `PlayController` |

Игровые механики (квиз, аукцион, рынок, «Своя игра», кейс, рулетка) описаны в
[04. Живые игры](../architecture/04-live-games.md) и контрактах
[`docs/design/`](../design/). Точные наборы полей и ограничений — в OpenAPI-схемах
портала и аннотациях контроллеров.

## Обновление OpenAPI-снимка

После изменения контроллеров, DTO или Swagger-аннотаций:

1. Перезапусти локальный backend на `127.0.0.1:16768`.
2. Сохрани свежую спецификацию:

   ```bash
   curl -fsS http://127.0.0.1:16768/v3/api-docs \
     -o docs-portal/snapshots/0.0.1/openapi.json
   ```

3. Пересобери и проверь портал:

   ```bash
   cd backend && ./gradlew javadoc
   cd ../docs-portal && npm run docs:build && npm run check
   ```

Скрипт `docs-portal/scripts/check-openapi.mjs` проверяет наличие `summary`,
`description`, ответов, параметров и примеров. Не редактируйте JSON-снимок вручную,
если можно получить его из запущенного backend: ручная правка легко расходится с
кодом.
