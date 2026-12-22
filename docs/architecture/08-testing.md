# 08. Тестирование и проверка качества

Раздел описывает, какие проверки есть в репозитории, что именно они проверяют, как запускать backend- и frontend-тесты, как устроены Testcontainers/изоляция схем, как проверять миграции и фичи вручную (включая локальный прокси и Tuna) и какие пробелы остаются. Все утверждения ниже сверены с кодом тестов, `build.gradle.kts`, `package.json`, workflow и фактическим запуском frontend-проверок 19.12.2026.

## 8.1. Backend-тесты: расположение и стек

- Каталог: `backend/src/test/java/com/cards/...` — 32 Java-файла, из них **30 тестовых классов**, базовый класс `support/AuthenticatedApiTest` и тестовая конфигурация `accounts/auth/RegistrationWebConfiguration`.
- Всего в тестовых классах **174 аннотации `@Test`/`@ParameterizedTest`** (фактическое число запусков больше за счёт параметризованных кейсов, например границ длины полей).
- Стек (`backend/build.gradle.kts`): Java toolchain **25**, Spring Boot `4.1.1`, `spring-boot-starter-test` (JUnit 5, AssertJ, Mockito, MockMvc, Spring Test), `org.testcontainers:testcontainers-junit-jupiter`. Flyway и PostgreSQL доступны тестам как основные зависимости приложения. JaCoCo/PMD/Checkstyle в сборке не подключены.
- `tasks.test { useJUnitPlatform() }`; запуск — Gradle-обёрткой `gradlew`/`gradlew.bat`.

### Классификация тестов

| Тип | Что использует | Классы | Что проверяет |
|---|---|---|---|
| Чистые unit/rule-тесты (без Spring и БД) | JUnit 5, AssertJ/Mockito, местами `MockMultipartFile` | `BcryptSha256PasswordEncoderTest`, `AuctionRulesTest`, `CaseRulesTest`, `EconomyRulesTest`, `JeopardyOralQuestionTest`, `ImageStorageTest`, `MarketVideoStorageTest`, `GameImageControllerTest`, `PlayRequestValidationTest`, `AuctionMigrationPostgresTest`* | арифметика и правила, сериализация/валидация запросов, ранняя валидация файлов |
| Mockito-тесты сервисов и кэшей | Mockito | `AuthServiceTest`, `AccessServiceTest`, `CardServiceTest`, `DeckServiceTest`, `UserServiceTest`, `UpdateProfileRequestTest`, `DemoDataTest`, `RecentDecksCacheTest`, `PublishedQuestionCacheTest` | бизнес-логика сервисов и fallback кэшей без реальных PostgreSQL/Mongo/Redis |
| HTTP-тесты через MockMvc с моками сервисов | MockMvc, Spring Security filter chain, `@MockitoBean` | `RegistrationHttpTest` (`@SpringJUnitWebConfig`), `PlayRequestValidationTest` (standalone MockMvc) | валидация DTO, коды ответов, формат JSON, что сервис не вызывается при невалидном запросе |
| HTTP-интеграционные с полным Spring-контекстом | `@SpringBootTest`, Testcontainers PostgreSQL + MongoDB, MockMvc с фильтрами | `ProfileHttpTest`, `DeckHttpTest`, `CardHttpTest`, `JeopardyGuestSecurityTest`, `DemoIntegrationTest`† (все наследуют `AuthenticatedApiTest`) | реальные контроллеры + JPA/Mongo + Security + GlobalExceptionHandler |
| Интеграционные PostgreSQL-срезы | Testcontainers PostgreSQL или внешний PostgreSQL, Flyway, `@SpringBootTest` минимального контекста | `RegistrationPostgresTest` | регистрация/вход/хеши/гонка регистраций через HTTP и реальную БД |
| Standalone PostgreSQL-тесты (без Spring-контекста) | `JdbcTemplate`/`DriverManagerDataSource`, Flyway в отдельной схеме, вручную собранные сервисы и транзакционные прокси | `RefreshTokenPostgresTest`, `GameConstructorPostgresTest`, `LobbyPostgresTest`, `AuctionMigrationPostgresTest` | ротация refresh-токенов, черновики/публикация/версии, лобби и все игровые режимы, гонки, БД-ограничения |
| Условные интеграции с Garage | `@EnabledIfEnvironmentVariable(CARDS_TEST_GARAGE=true)` | `GarageIntegrationTest`, `DemoIntegrationTest` | запись/чтение WebP в реальном Garage; демо-данные с изображениями |

\* `AuctionMigrationPostgresTest` фактически относится к PostgreSQL-тестам (см. ниже), указан здесь только для полноты списка файлов с одной проверкой.
† `DemoIntegrationTest` дополнительно требует `CARDS_TEST_GARAGE=true` и Garage.

## 8.2. Что проверяют ключевые backend-классы

### Аккаунты, аутентификация, профиль

#### Приёмка входа по имени или почте

Из каталога `backend` выполните `./gradlew verifyAuthCoverage test --tests '*RegistrationPostgresTest' --continue`. Для PostgreSQL нужен Docker. Проверьте, что интеграционные тесты не пропущены.

- Регистрация требует email, username и пароль. После удаления пробелов по краям имя должно быть уникальным. Для двух параллельных регистраций с одним именем и разными адресами ожидаются 201 и 409.
- `RegistrationHttpTest` проверяет вход с полем `username` и обратную совместимость поля `email` с текущей формой. В обоих случаях требуется пароль.
- `AuthServiceLoginTest` использует Spring DaoAuthenticationProvider. При входе по имени или почте оба токена должны принадлежать владельцу проверенного пароля, даже если его адрес совпал с чужим именем.
- При совпадении email и чужого username приоритет имеет email. Для входа второй владелец может использовать свою почту. После проверки пароля сервис использует ID из principal, при обновлении — ID из записи refresh-токена.
- Уникальность `users.username` закреплена ограничением в `V1__baseline.sql` и проверяется при регистрации. Тесты с Hibernate `create-drop` создают отдельную схему и не проверяют baseline Flyway; миграцию baseline на чистой схеме проверяют standalone PostgreSQL-тесты.
- `verifyAuthCoverage` требует 100% строк и ветвей `AuthService` и `CustomUserDetailsService`. Отчёт `build/reports/jacoco/authCoverage/html/index.html` строится и при падении проверок. Для приёмки нужны также успешные тесты.

- **`AuthServiceTest`** (7 методов) — `register`: обрезает пробелы в username, кодирует пароль, сохраняет роль `USER`; при существующем email отклоняет до хеширования/сохранения; гонку с `DataIntegrityViolationException` и SQLState `23505` превращает в «email занят»; прочие unique-нарушения и прочие ошибки сохранения пробрасывает без повторной проверки email.
- **`BcryptSha256PasswordEncoderTest`** (3) — проверяет совместимость с эталонным хешем Passlib `bcrypt_sha256` v2, поддержку изменяемого Unicode-входа и старых BCrypt-хешей, а также что новый формат не преобразует сырой `CharSequence` в `String` (защита от лишней копии пароля).
- **`RegistrationHttpTest`** — HTTP-контракт `/api/auth/register` с замоканным `AuthService`: `201` и строго `{"status":"OK"}` без токена, `409` для занятого email, `400` для отсутствующих/пустых/пробельных полей, некорректного email, границ длины (`email` 254/255, `username` 100/101, ASCII-пароль 8/72/73, кириллический пароль 72/73), нечитаемого/отсутствующего JSON; проверяет, что невалидный запрос не доходит до сервиса.
- **`RegistrationPostgresTest`** (6) — Testcontainers PostgreSQL + Spring-срез (`AuthService`, `RefreshTokenService`, `PasswordConfig`, `AuthenticationConfig`, `CustomUserDetailsService`, Flyway, JPA): сохраняет аккаунт и bcrypt-хеш, вход со старым BCrypt-хешем, разные соли для одинаковых паролей, дубликат email не перезаписывает аккаунт, два конкурентных запроса дают `201` и `409` и одну запись; `JwtService` замокан, `PasswordEncoder` — spy.
- **`RefreshTokenPostgresTest`** (4) — ротация refresh-токена и отзыв всей семьи при повторном использовании старого токена; отклонение истёкших и неизвестных токенов; `logout` отзывает только текущую семью, другие устройства остаются; `revokeAllForUser` отзывает все устройства.
- **`ProfileHttpTest`** (6, наследник `AuthenticatedApiTest`) — `GET /api/users/me` по JWT с `Cache-Control: no-store`, отсутствие пароля/хеша в ответе, недоступность без токена, `PATCH` email/пароля/имени/описания (старый JWT продолжает работать после смены email), `409` при дубликате email, валидация, удаление аккаунта удаляет только его колоды/карточки (чужие остаются).
- **`UpdateProfileRequestTest`** (3) — Jackson десериализует пароли в изменяемые массивы, `toString()` не раскрывает пароль, `clearPasswords()` вызывается и при ошибке валидации, и при ошибке поиска пользователя.
- **`UserServiceTest`** (8) — пустые email/пароль игнорируются; email проверяется на уникальность и меняется; дубликат отклоняется; пароль хешируется; массивы очищаются при успехе и ошибке; описание можно обновить/очистить без пароля; смена email/пароля требует верный `currentPassword`; при удалении аккаунта сначала удаляется контент, затем аккаунт.

### Контент: доступ, колоды, карточки

- **`AccessServiceTest`** (4) — владелец читает/пишет независимо от `isPublic`; другой аккаунт читает только публичную колоду; приватная чужая и запись в чужую отклоняются `AccessDeniedException`; отсутствующая колода даёт `NotFoundException` и для чтения, и для записи.
- **`DeckServiceTest`** (3) — по умолчанию создаётся `NORMAL`, явный `QUIZ` сохраняется; удаление аккаунта/контента удаляет карточки до колод; при отсутствии колод удаление пропускается.
- **`DeckHttpTest`** (10, `AuthenticatedApiTest`) — реальные HTTP + PostgreSQL + MongoDB: приватная колода требует владельца/аутентификации; другой аккаунт читает публичную, но не может обновить/удалить; отсутствующая колода → `404`; создание с максимальными длинами полей; список только своих колод с сортировкой/пагинацией; обновление сохраняет `id`; валидация границ; удаление удаляет только указанную колоду и её карточки; категории «Своей игры» принадлежат колоде и не удаляются, пока в них есть карточки; смена игрового режима не меняет карточки.
- **`CardServiceTest`** (5) — замена сторон с сохранением серверного `id`; сохранение/сохранение при отсутствии `depth`; отклонение карточки из другой колоды; отказ при отсутствии прав записи.
- **`CardHttpTest`** (12, `AuthenticatedApiTest`) — несколько правильных ответов и `answerRule`; пакетное создание только в своей колоде; `imageId` сохраняется для старых клиентов и может быть явно удалён; создание в колоде из пути с сохранением порядка блоков; список только карточек запрошенной колоды; обновление обеих сторон и сохранение принадлежности колоде; удаление только указанной карточки (повтор → `404`); анонимный доступ запрещён даже к публичной колоде; другой аккаунт читает только публичную; отсутствующая колода → `404` для списка/создания; карточка из чужой/несуществующая → `404`; нечитаемые тела запросов отклоняются без записи в MongoDB.

### Кэши и медиа

- **`RecentDecksCacheTest`** (3) — попадание в кэш без обращения к MongoDB, инвалидация во время загрузки не публикует устаревшую страницу, при недоступном Redis чтение идёт из MongoDB. Redis-бакет смоделирован через Mockito.
- **`PublishedQuestionCacheTest`** (1) — кэширует опубликованный вопрос с TTL 10 минут, повторное чтение не загружает вопрос снова, при ошибке Redis возвращает данные загрузчика.
- **`ImageStorageTest`** (2) — пустой, слишком большой (>10 МиБ) и неподдерживаемый (`<svg/>`) файл отклоняются до обращения к хранилищу; GIF отклоняется даже как валидное изображение (разрешены только JPEG/PNG).
- **`MarketVideoStorageTest`** (1) — пустой и не-MP4 файл отклоняются до обращения к БД/хранилищу.
- **`GameImageControllerTest`** (1) — если сервис не нашёл изображение текущего раунда для гостя (`NotFoundException`), контроллер не обращается к `ImageStorage` (юнит-проверка на моках).
- **`GarageIntegrationTest`** (1, `CARDS_TEST_GARAGE=true`) — загружает PNG через `ImageStorage` в реальный Garage (`http://127.0.0.1:3900`, бакет `cards-images`), читает WebP (проверяет заголовки `RIFF`/`WEBP`), удаляет объект. Требует `GARAGE_ACCESS_KEY`/`GARAGE_SECRET_KEY` и запущенный Garage.
- **`DemoDataTest`** (1) — если демо-аккаунт уже существует, демо-инициализация не вызывает сервисы и не меняет его.
- **`DemoIntegrationTest`** (1, `CARDS_TEST_GARAGE=true`, наследник `AuthenticatedApiTest`) — включает демо-режим динамическими свойствами (`app.demo.enabled=true`, `app.demo.password=demo-test-password`, ключи Garage из env), проверяет, что созданы демо-владелец, одна коллекция и одно опубликованное мероприятие со всеми шестью типами этапов (`QUIZ`, `MARKET`, `JEOPARDY`, `AUCTION`, `ROULETTE`, `CASE`), у карточек и рынка есть изображения; в `finally` удаляет созданные объекты из Garage.

### Игровые правила, валидация запросов, безопасность гостевых маршрутов

- **`EconomyRulesTest`** (2) — квиз: быстрый правильный ответ получает бонус, опоздавший отклоняется; рынок: пот распределяется целиком, обрабатываются «нет победителей» и «нет ставок».
- **`AuctionRulesTest`** (5) — первая ставка может равняться стартовой цене; линейный шаг постоянен; экспоненциальный шаг удваивается после каждой принятой ставки; шаг насыщается на `Long.MAX_VALUE` без переполнения; дедлайн продлевается только для ставок внутри финального окна.
- **`CaseRulesTest`** (4) — выбор сектора по кумулятивным весам пропускает нулевые веса; выход за диапазон/пустые веса отклоняются; процент выбирается включительно на всём отрезке; `percentDelta` усекает к нулю и работает с отрицательным балансом.
- **`JeopardyOralQuestionTest`** (1) — для устного вопроса «Своей игры» старый правильный вариант из `quizOptions` переносится в текст ответа, а список вариантов остаётся пустым.
- **`PlayRequestValidationTest`** (2) — Bean Validation на record-запросах `PlayController` (`Choice`, `Bet`): отсутствующие/некорректные поля отклоняются; через standalone MockMvc `POST /api/sessions/{id}/game/resolve` без `option` даёт `400` и не вызывает `PlayService`.
- **`JeopardyGuestSecurityTest`** (3, `AuthenticatedApiTest`) — `POST /api/sessions/join` без JWT → `401`, с JWT → доходит до валидации комнаты (`404`); гостевые маршруты `/api/lobby/{id}/game/roulette`, `/roulette/bet`, `/jeopardy`, `/jeopardy/answer`, `/jeopardy/ready` доступны без аккаунта (доходят до проверки комнаты/токена): `GET`/валидные тела → `404` для несуществующей комнаты, `ready` без токена → `401`.

### Черновики, публикация, лобби и игровые режимы (PostgreSQL)

**`GameConstructorPostgresTest`** (15, standalone PostgreSQL + Flyway в отдельной схеме) — конструктор мероприятий:

- порядок этапов и владение сохраняются при повторе и обновлении; две конкурентные правки одной ревизии принимают только одну;
- сохранение и копирование в неизменяемую версию настроек рынка, квиза, рулетки, кейса, аукциона; старые клиенты не затирают настройки квиза/начальный баланс/переходы;
- настройки динамического баланса сохраняются и не меняются в опубликованной версии;
- публикация «Своей игры»: смешанные карточки в одной категории, категории из коллекции, устный ответ без вариантов, независимость вопроса и защиты ответа, откат при ошибке публикации, отказ при нулевом весе сектора кейса, удаление только данных владельца.

**`PlayViewContractPostgresTest`** фиксирует вложенную структуру HTTP-ответа и ролевую видимость данных викторины и рынка, включая подготовку, раскрытие результата, личные ответы и ставки, банк и видео. Также проверяет общий снимок кейса и рулетки. Это тесты существующего поведения, а не утверждение о правильности всех правил: например, общий `View.availableBalance` рулетки не учитывает резерв, в отличие от `RouletteState`. Полного покрытия всех фаз и режимов этим классом пока нет; дополнительные сценарии находятся в `LobbyModesPostgresTest`. Запуск: `cd backend && ./gradlew test --tests '*PlayViewContractPostgresTest'`.

**`PlayViewTransactionPostgresTest`** проверяет `readOnly` / `REPEATABLE READ`: при конкурентном подтверждённом изменении ведущий и игрок продолжают видеть прежний снимок до завершения транзакции, а следующее чтение видит новое значение. **`PlayViewQueryCountPostgresTest`** фиксирует число вызовов JDBC для чтений викторины и рынка, включая скрытый и открытый для игрока банк; Hibernate и служебные команды транзакции в этот счётчик не входят. Значения для рынка зафиксированы после выделения reader-ов и служат базой для следующих изменений, а не сравнением с измерением до рефакторинга.

Фронтенд проверяет временный адаптер вложенного HTTP-ответа команд и опроса через
`cd frontend && npm run test:game-view`. Он возвращает прежний внутренний
`GameView` только для помеченных игровых маршрутов; ответы отдельных режимов
проходят без преобразования. Проверка типов: `vue-tsc --noEmit -p tsconfig.json`.

**`LobbyPostgresTest`**, **`LobbyModesPostgresTest`** и **`LobbyScoresPostgresTest`** — 55 сценариев жизненного цикла лобби, игровых режимов и подсчёта баллов. Общая `LobbyPostgresFixture` запускает PostgreSQL и создаёт отдельную схему для каждого теста:

- лобби: удаление мероприятия только владельцем; открытие только опубликованного/валидного черновика; переиспользование текущей версии комнаты; закрытие и открытие другого мероприятия; конкурентное открытие двух мероприятий создаёт одну комнату; явная замена старой комнаты; повторный join с тем же `requestId` и область действия токена одной комнатой; отклонение чужого `inviteId`; конкурентная борьба за 30-е место; kick без потери места; явный `leave` и освобождение места; попытка покинуть идущую игру не блокирует других;
- вход аккаунта: использование имени профиля, переподключение без дубля, повторный вход во время игры без потери счёта, гость и аккаунт с одинаковым именем различаются;
- корректировки: аудит и идемпотентность, конкурентные повторы применяются один раз;
- квиз: скрытие ответа и начисление один раз при повторах; правило `ANY`/`ALL`, запрет нескольких выборов для `ANY`; истечение вопроса при чтении и отказ опоздавшему ответу; одновременные разные ответы — принимается один;
- рынок: резервирование баланса и расчёт пула один раз; пресет-исход скрыт и раскрывается ведущим один раз; видео рынка требует запуска ведущим и раскрывается только после воспроизведения; рынок и квиз идут по порядку и сохраняются между чтениями;
- аукцион: `TIMED` проверяет ставки, продлевает дедлайн только у границы и списывает один раз; `HOST` без таймера, побеждает высшая ставка; лот без ставок пропускается и открывается следующий;
- рулетка: конкурентные ставки не тратят один баланс дважды; веса секторов и расчёт нескольких ставок один раз;
- кейс: авто-режим прокручивает для каждого игрока и записывает эффект один раз; `HOST`-режим тянет процент из баланса каждого игрока и крутится по команде ведущего один раз;
- «Своя игра»: владение категориями/вопросами, голосование и `ROUND_ROBIN`, выбор первого готового и начисление один раз, передача очереди после неверного/неполного ответа, очередь нажатий, таймаут и штраф за неверный ответ, закрытое чтение ведущего не двигает раунд;
- рейтинг: снимок рангов сохраняет ничьи и идемпотентен; снимок и бросок лидера атомарны и повторяемы; бросок требуется только при единоличном лидере выше порога, пропускается при ничьей/неположительном втором месте/без модификаторов; результат отдаёт серверную отрицательную дельту;
- автопереход: настройки перехода копируются из опубликованной версии и переживают перезагрузку/отключение; автопереход можно прервать и он возобновляется после задержки;
- блокировки/чтение: чтение состояния не ждёт блокировку сессии; закрытая сессия не рассчитывает и не принимает команды; измеряется конкурентная регистрация готовности; HTTP-сценарий ведущий+гость проходит квиз целиком.

**`AuctionMigrationPostgresTest`** (1, standalone PostgreSQL + Flyway) — на чистой схеме применяет baseline, проверяет, что `dispute_method` по умолчанию `HIGHEST_BID`, и что legacy-значение `HOST` отклоняется CHECK-ограничением.

**`RegistrationPostgresTest`** и **`AuthenticatedApiTest`-наследники** дополнительно проверяют полный Spring-контекст и HTTP-слой (см. выше).

## 8.3. Как запускаются backend-тесты

### Локально (JDK 25 + Docker)

```powershell
cd backend
.\gradlew.bat test
```

```bash
cd backend
./gradlew test
```

Точечно:

```bash
cd backend
./gradlew test --tests 'com.cards.modules.accounts.auth.*'
./gradlew test --tests 'com.cards.modules.games.engine.Lobby*PostgresTest'
./gradlew test --tests 'com.cards.modules.content.deck.DeckHttpTest'
```

Полная сборка (в production-workflow используется без тестов):

```bash
cd backend
./gradlew clean build
```

Требуется JDK 25 (toolchain в `build.gradle.kts`) и Docker для интеграционных тестов. В Windows PowerShell используй `.\gradlew.bat`, в Git Bash/Linux/macOS — `./gradlew`; `Dockerfile` отдельно нормализует переводы строк `gradlew` (LF) перед сборкой.

### Через Docker (из README)

```bash
# из корня репозитория
docker build --target build -t 67-cards-backend-test .
docker run --rm 67-cards-backend-test ./gradlew --no-daemon test
```

Если тесты должны поднимать Testcontainers внутри контейнера, на Linux нужен доступ к сокету Docker:

```bash
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock \
  67-cards-backend-test ./gradlew --no-daemon test
```

На Windows проще запускать `.\gradlew.bat test` локально с JDK 25 и Docker Desktop либо использовать Linux/WSL с проброшенным сокетом. В README отдельно предупреждается: если тестовый контейнер не видит Docker, тесты с Testcontainers могут быть пропущены.

### Почему тестам нужен Docker и что происходит без него

- **`AuthenticatedApiTest`** (и все наследники: `ProfileHttpTest`, `DeckHttpTest`, `CardHttpTest`, `JeopardyGuestSecurityTest`, `DemoIntegrationTest`) помечен `@Testcontainers(disabledWithoutDocker = true)`: без Docker весь класс пропускается JUnit.
- **`RegistrationPostgresTest`** также `@Testcontainers(disabledWithoutDocker = true)`.
- **Standalone PostgreSQL-тесты** (`RefreshTokenPostgresTest`, `GameConstructorPostgresTest`, `LobbyPostgresTest`, `AuctionMigrationPostgresTest`) в `@BeforeAll` проверяют `DockerClientFactory.instance().isDockerAvailable()` через `assumeTrue(...)`; без Docker тесты не падают, а помечаются skipped (aborted assumption).
- **`GarageIntegrationTest`** и **`DemoIntegrationTest`** дополнительно требуют `CARDS_TEST_GARAGE=true` и доступный Garage с ключами.
- Чистые unit/MockMvc-тесты без БД (например, `AuthServiceTest`, `BcryptSha256PasswordEncoderTest`, `*RulesTest`, `ImageStorageTest`, `MarketVideoStorageTest`, `RegistrationHttpTest`, `PlayRequestValidationTest`, `GameImageControllerTest`, `JeopardyOralQuestionTest`, `DemoDataTest`, `UpdateProfileRequestTest`, `AccessServiceTest`, `CardServiceTest`, `DeckServiceTest`, `UserServiceTest`, `RecentDecksCacheTest`, `PublishedQuestionCacheTest`) работают без Docker и без сети.

### Внешний PostgreSQL вместо Testcontainers

Для standalone PostgreSQL-тестов можно не поднимать Testcontainers, а указать существующую тестовую БД:

```powershell
$env:CARDS_GAME_TEST_JDBC_URL = 'jdbc:postgresql://127.0.0.1:5432/cards_test'
$env:CARDS_GAME_TEST_DB_PASSWORD = '<пароль тестовой БД>'
cd backend
.\gradlew.bat test --tests 'com.cards.modules.games.engine.Lobby*PostgresTest'
```

```bash
CARDS_GAME_TEST_JDBC_URL='jdbc:postgresql://127.0.0.1:5432/cards_test' \
CARDS_GAME_TEST_DB_PASSWORD='<пароль тестовой БД>' \
./gradlew test --tests 'com.cards.modules.games.engine.*PostgresTest'
```

Особенности по коду:

- если `CARDS_GAME_TEST_JDBC_URL` задан, контейнер не стартует, а `@BeforeAll` сразу возвращается; пароль берётся из `CARDS_GAME_TEST_DB_PASSWORD`;
- в тестах имя пользователя БД захардкожено как `cards_test` (константа `TEST_USER`/`USER`), поэтому внешний сервер должен иметь пользователя `cards_test` с паролем из `CARDS_GAME_TEST_DB_PASSWORD` и доступ к базе из URL; это **не production-база** — тесты создают и удаляют схемы;
- каждый тест создаёт уникальную схему (`refresh_test_<uuid>`, `game_test_<uuid>`, `lobby_test_<uuid>`, `auction_baseline_<uuid>`), применяет туда Flyway, ставит её схемой по умолчанию и удаляет `DROP SCHEMA ... CASCADE` в `@AfterEach` (в `AuctionMigrationPostgresTest` удаление схемы не реализовано — остаётся мусорная схема в тестовой БД);
- переопределение через `CARDS_GAME_TEST_JDBC_URL` работает только в четырёх standalone-классах; `AuthenticatedApiTest` и `RegistrationPostgresTest` всегда используют Testcontainers;
- в `AuthenticatedApiTest` контейнеры: `postgres:18.6-alpine3.24` и `mongo:8` (в `docker-compose.yml` для приложения используется `mongo:7` из-за ограничений ARM64/Raspberry Pi — это расхождение версий тестовой и runtime-среды).

### Изоляция схем и Flyway в тестах

- Standalone-тесты не поднимают Spring-контекст: создают `DriverManagerDataSource` на контейнер/внешний URL, вызывают `Flyway.configure().dataSource(dataSource).schemas(schema).load().migrate()`, затем `dataSource.setSchema(schema)` и `JdbcTemplate`. Это одновременно проверка миграции `V1__baseline.sql` на чистой схеме и изоляция данных между тестами.
- `GameConstructorPostgresTest` собирает сервис вручную, оборачивая его `ProxyFactory` + `TransactionInterceptor`/`JdbcTransactionManager` (`@Transactional` работает как в приложении).
- `LobbyPostgresFixture` дополнительно поднимает `LocalContainerEntityManagerFactoryBean` с пакетами `com.cards.modules.games.persistence`, `hibernate.hbm2ddl.auto=validate` и `JpaTransactionManager`, проверяя соответствие JPA-сущностей (`PublishedStage`, `RankingPlayer`) схеме Flyway; `PlayService` использует этот же менеджер транзакций, что и JDBC-операции.
- `AuthenticatedApiTest` использует `@SpringBootTest(classes = App.class, properties = { "spring.jpa.hibernate.ddl-auto=create-drop", "logging.file.name=", "app.jwt.secret=<тестовый ключ>" })`, оба контейнера через `@Container`, `@DynamicPropertySource` для URL/логина/пароля и `@DirtiesContext`; MockMvc собирается из `WebApplicationContext` с полным `FilterChainProxy` (Security). Тесты создают пользователей и колоды helper-методами (`createUser`, `bearer`, `saveDeck`, `saveCard`).

## 8.4. Frontend-тесты и проверки

### 8.4.1. `node --test` (чистые JS/TS-модули)

Запуск из `frontend` (Node 24+; проверено на Node 25/26):

```bash
cd frontend
node --test test/*.test.mjs
```

Скрипта `test` в `frontend/package.json` нет — команда запускается напрямую. В `frontend/test` девять файлов и **33 теста**; фактический результат: **33 passed, 0 failed**. Тесты импортируют `.mjs`/`.ts`-модули (Node исполняет TypeScript без сборки).

| Файл | Тестов | Что проверяет |
|---|---:|---|
| `card-draft.test.mjs` | 1 | `useCardDraft` на реактивном объекте (Vue proxies): изменение `quizOptions`/`correctOption` помечает черновик грязным, `flush()` сохраняет снимок с вложенными полями и `front`, `dispose()` корректно завершает |
| `case-reel.test.mjs` | 1 | `caseReelItems` исключает сектора с нулевым весом, сохраняет индекс спрайта/эффект; `caseReelStrip` ставит результат в `CASE_REEL_WINNER_INDEX`; пустой ввод даёт пустую ленту |
| `jeopardy-board.test.mjs` | 1 | `boardRows` выравнивает категории с разными наборами очков (включая дубли 100/100 и 200 у другой категории), `boardQuestion` находит вопрос или `undefined`, пустой список даёт `[]` |
| `notebook.test.mjs` | 2 | `parseCardLine` разбивает вопрос/ответ по `->`/типизированному разделителю и не ломается на вложенных `->`; `sameCardLine` считает типизированный и отображаемый разделитель одной карточкой |
| `outline.test.mjs` | 9 | `parseOutline`/`outlineCard`: ответ остаётся на родителе, вложенные пункты — отдельные карточки; ошибки `invalid-answer`, `conflicting-answer`, `empty-question`, невидимый разделитель `\u2063`; `repairOutlineDeletion` сохраняет ответ при удалении/замене вопроса и не переносит ответ на соседа |
| `tables.test.mjs` | 1 | `setTable` добавляет/меняет таблицы, сохраняя остальные блоки, и бросает `missing-table` при неверном индексе |
| `game-editor.test.mjs` | 6 | метаданные и неизвестные типы этапов, фабрики шести механик и независимость вложенных структур, presentation/доступность коллекций, перемещение элементов, legacy-черновики, `deepEqualJson`/`mergeSavePayload` |
| `game-editor-validation.test.mjs` | 5 | граничные значения валидаторов викторины, рынка, рулетки, кейса, аукциона, «Своей игры», общих настроек; нормализация `maxBet` не мутирует форму |
| `game-autosave.test.mjs` | 9 | debounce последнего снимка, сериализация запросов, сохранение правок во время запроса, объединение источников с актуальной ревизией, ошибка/retry, отмена расписания, валидационная ошибка, свежесть ответа, конфликт ревизий, сброс контекста при смене игры |


Это тесты вспомогательной логики, чистых функций редактора игр и контроллера автосохранения; рендер Vue-компонентов, `useApi`/auth и страниц ими не покрыт.

### 8.4.2. ESLint

```bash
cd frontend
npm run lint        # eslint .
npm run lint:fix    # eslint . --fix
```

Конфигурация: `eslint.config.mjs` использует `withNuxt()` из `@nuxt/eslint` и игнорирует `app/utils/roulette-scene/**` (вендорный код). Фактический запуск: **exit 0, замечаний нет**. В production-workflow frontend `npm run lint` выполняется перед сборкой.

### 8.4.3. `nuxt typecheck` (актуальные предсуществующие ошибки)

Скрипта `typecheck` в `package.json` нет; используется встроенная команда Nuxt/vue-tsc:

```bash
cd frontend
npx nuxt typecheck
```

Фактический запуск 19.12.2026: **exit 1, 4 ошибки** (все — предсуществующие, не связанные с этой документацией):

```text
app/pages/decks/[id].vue(600,13): error TS2322: Type 'string' is not assignable to type 'number'.
app/utils/apiEndpoints.ts(1,90): error TS2307: Cannot find module '~/types/user/auth/userAuth' or its corresponding type declarations.
app/utils/apiEndpoints.ts(2,56): error TS2307: Cannot find module '~/types/content/deck' or its corresponding type declarations.
app/utils/apiEndpoints.ts(3,27): error TS2307: Cannot find module '~/types/content/card' or its corresponding type declarations.
```

Пояснения по коду:

- `app/pages/decks/[id].vue:600` — у `UTextarea` указано `rows="1"` (строка), тогда как проп ожидает число; исправление — `:rows="1"`.
- В `app/utils/apiEndpoints.ts` строки 1–3 импортируют типы через алиас `~/...`; сами файлы существуют (`app/types/user/auth/userAuth.ts`, `app/types/content/deck.ts`, `app/types/content/card.ts`), а строка 4 с относительным импортом `../types/content/game` ошибки не даёт. Вероятная причина — этот же файл импортируется из `nuxt.config.ts` и проверяется в node-контексте, где алиас `~` не настроен; корневая причина не проверялась. Вариант исправления — относительные импорты или вынос общих путей в отдельный модуль без `~`.
- В `docs/design/frontend-redesign.md` и `docs/HANDBOOK.md` встречаются более старые списки ошибок (вплоть до `JeopardyPanel`, `nuxt.config.ts`, «12/12 тестов») — они не соответствуют текущему состоянию; актуальны команды и вывод выше.
- Новые изменения не должны добавлять новые ошибки typecheck; как минимум не увеличивать их число. Автоматического гейта по typecheck в CI нет.

### 8.4.4. Сборка и ручная проверка

```bash
cd frontend
npm ci
npm run dev
# production-подобная статическая сборка:
NUXT_APP_BASE_URL=/67-cards/ NUXT_PUBLIC_API_BASE=https://backend-ssnagin.ssngn.ru/67-cards npm run generate
```

Сборка `npm run generate` создаёт SPA-файлы (`index.html`, `200.html` fallback, `_nuxt/`), как в `.github/workflows/frontend.yml`. В production-workflow после выкладки выполняется curl-проверка страниц и бандла.

## 8.5. Ручные сценарии и чек-листы

Браузерные/визуальные проверки по `AGENTS.md` выполняются только по явному запросу («открой в браузере», «проверь визуально», «сделай скриншот», «протестируй фронтенд»); без такого запроса ограничиваемся кодом, линтом, тестами и сообщаем, что визуальная проверка не выполнялась. Ниже — сценарии, которые нужно пройти при такой проверке.

### 8.5.1. Чек-лист фичи (общий)

1. **Миграции.** Если менялась схема PostgreSQL — новая миграция `V{n}__*.sql` в `backend/src/main/resources/db/migration/`, не правка уже применённого `V1__baseline.sql`. Приложение стартует с `spring.jpa.hibernate.ddl-auto=validate`; тесты standalone-Postgres мигрируют чистую схему.
2. **Backend-тесты.** Запустить затронутые классы, затем полный `test` при доступном Docker; убедиться, что интеграционные тесты не пропущены (в отчёте не skipped) — особенно `LobbyPostgresTest`/`GameConstructorPostgresTest`/`*HttpTest`.
3. **Контракт API.** Проверить пути/методы/DTO одновременно в контроллере, `frontend/app/utils/apiEndpoints.ts` и (если есть) тестах; коды ошибок и `Cache-Control` не изменились неожиданно.
4. **Frontend-типы.** `npx nuxt typecheck`: не появилось новых ошибок относительно четырёх перечисленных; `npm run lint` — 0 ошибок.
5. **Frontend-логика.** `node --test test/*.test.mjs` — 33/33; при изменении утилит добавить/обновить тест.
6. **Браузер/мобилки/презентация** (если запрошено): пройти сценарий на ширинах игрока 320×568, 360×800, 390×844; ведущего/автора 1024×768, 1280×800, 1440×900; презентации 1920×1080. Проверить длинные имена/тексты, 30 игроков, нулевые/отрицательные балансы, состояния загрузки/пусто/ошибка/оффлайн, клавиатурный фокус, `prefers-reduced-motion`, контраст.
7. **Безопасность.** Для нового маршрута: кто может (владелец/любой аккаунт/гость с токеном/аноним), нет ли чужих данных в DTO, не раскрывается ли ответ до `RESULT`, не логируются ли секреты, учтены ли лимиты загрузок и `no-store` для приватных ответов.
8. **Документация.** Обновить `docs/architecture` и при необходимости `docs/design`/`README`.

### 8.5.2. Проверка миграций на чистой БД

Автоматически (рекомендуется в первую очередь):

- `LobbyPostgresTest`, `GameConstructorPostgresTest`, `RefreshTokenPostgresTest` на каждом тесте создают новую схему и применяют Flyway — это проверка baseline на пустой схеме;
- `AuctionMigrationPostgresTest` отдельно проверяет ограничения baseline;
- `RegistrationPostgresTest` и `AuthenticatedApiTest` поднимают контейнеры PostgreSQL; в `AuthenticatedApiTest` схема пересоздаётся Hibernate (`ddl-auto=create-drop`), поэтому для проверки именно миграции опирайся на standalone-тесты (`RefreshTokenPostgresTest`, `GameConstructorPostgresTest`, `LobbyPostgresTest`, `AuctionMigrationPostgresTest`).

Локально на чистой БД (без запуска из этой сессии; команды — по [07-deployment-and-ops.md](./07-deployment-and-ops.md), раздел 7.6):

1. Остановить `spring-app`, удалить и пересоздать базу `cards_db` в контейнере PostgreSQL (см. 7.6 «Только пересоздать PostgreSQL-базу»), либо поднять новый пустой том PostgreSQL.
2. Запустить/пересобрать `spring-app`; Flyway применит `V1__baseline.sql` и последующие `V{n}`.
3. Проверить лог старта (`Started App`, отсутствие ошибок Flyway/Hibernate validate) и историю миграций:
   ```sql
   SELECT installed_rank, version, description, success
   FROM flyway_schema_history
   ORDER BY installed_rank;
   ```
4. При ошибке `Migration checksum mismatch` из-за правки уже применённой миграции — пересоздать БД (или `flyway repair` только осознанно локально); в production исправлять только новой миграцией.
5. Помнить: пересоздание базы удаляет пользователей/мероприятия/сессии PostgreSQL; MongoDB, Garage и Redis при этом сохраняются (см. 7.6), а `down -v` удаляет и их.

### 8.5.3. Проверка через локальный прокси и Tuna

**Локальный прокси Nuxt (порт 3000 → backend 16768):**

- Поднять backend (Compose) и `npm run dev` (если сервер уже запущен — не перезапускать без запроса; см. `AGENTS.md`).
- Открыть `http://127.0.0.1:3000/67-cards/`. В DevTools → Network запросы к API должны идти на тот же origin `http://127.0.0.1:3000/api/...` (статус 200/201/204 или ожидаемая ошибка), а не на `:16768` напрямую — значит работает `routeRules`-прокси и `00.auth-config.ts` подставил `window.location.origin`.
- Проверить, что нет запросов на `/67-cards/api/...` (признак того, что `apiBase` не подставлен и `$fetch` добавил `app.baseURL`).
- Проверить, что при `NUXT_PUBLIC_API_BASE=http://127.0.0.1:16768` (прямой cross-origin режим) запросы идут на backend, а preflight `OPTIONS` возвращает `Access-Control-Allow-Origin: http://127.0.0.1:3000` (origin должен быть в `CORS_ALLOWED_ORIGINS`).

**Tuna (публикация локального фронта):**

- Направить туннель на `127.0.0.1:3000` (только фронт; backend наружу не публикуется).
- Открыть `https://<tuna-домен>/67-cards/`. Первое открытие HTML-страницы может показать предупреждение Tuna — подтвердить его один раз; дальше страница и API должны работать.
- В Network проверить: запросы к API идут на тот же origin `https://<tuna-домен>/api/...`; у них есть заголовок `tuna-skip-browser-warning: 1` (его добавляет `00.tuna-fetch.client.ts`); ответы — JSON/WebP/MP4, а не HTML-заглушка «Требуется подтверждение».
- Убедиться, что домен Tuna добавлен в `vite.server.allowedHosts` (`nuxt.config.ts`: конкретный домен и `.2na.am`), иначе Vite отклонит Host; домен также должен быть в `CORS_ALLOWED_ORIGINS`, если браузер ходит на внешний API напрямую.
- Для production-статики (не Tuna) внешний API идёт на `https://backend-ssnagin.ssngn.ru/67-cards`; там заголовок Tuna не нужен и не добавляется (запрос cross-origin).

### 8.5.4. Ручной сценарий по областям

**Аккаунт и профиль**

- Регистрация: `POST /api/auth/register` → `201 {"status":"OK"}`; повтор с тем же email → `409`; невалидный email/короткий пароль → `400`.
- Вход: `POST /api/auth/login` → `{accessToken, tokenType:"Bearer", refreshToken}`; после входа `GET /api/users/me` с `Authorization: Bearer …` возвращает `{id, username, email, role, description}` и `Cache-Control: no-store`; без токена → `401`.
- Refresh: `POST /api/auth/refresh` с текущим refresh-токеном возвращает новую пару; повтор со старым (уже ротированным) refresh-токеном → `401` и отзыв всей семьи (следующий refresh новым токеном тоже `401`).
- Logout: `POST /api/auth/logout` с refresh-токеном → `204`; последующий refresh этим токеном → `401`; другие устройства (другие семьи) продолжают работать.
- Смена пароля через `PATCH /api/users/me` отзывает все refresh-токены; старый access-JWT работает до истечения срока (не более 15 минут). Смена email без `currentPassword` → `409`/ошибка; с верным `currentPassword` — успех.
- `DELETE /api/users/me` → `204`: пользователь и его мероприятия/сессии удалены, его колоды/карточки исчезли; чужие данные на месте.

**Колоды, карточки, категории, медиа**

- Создать колоду `QUIZ` и `JEOPARDY`; проверить список/пагинацию только своих; чужой аккаунт читает публичную колоду, но `PUT/PATCH/DELETE` получает `403`, приватную не читает (`403`).
- Категории: создать в `JEOPARDY`; переупорядочить полным списком id; неполный/с дублями список → `409`; удалить категорию с карточками → `409`; после переноса карточек удаление → `204`.
- Карточка: создать/обновить/удалить; проверить `answerRule` и правильные варианты; `PUT` с карточкой из другой колоды/несуществующей → `404`; batch 1..100, пустой или >100 → `400`.
- Изображения: загрузить JPEG/PNG через multipart `file` → `{id}`; получить `GET` — `Content-Type: image/webp`, `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`; SVG/GIF/пустой/>10 МиБ → ошибка (409 для `IllegalArgumentException`; >50 МиБ отклонит multipart раньше); чужой аккаунт не получает приватное изображение; без авторизации — `401`.
- Видео рынка: загрузить MP4 (H.264, 1..300 с) → `{id}`; не-MP4, не-H.264, >300 с, пустой, >50 МиБ отклоняются; поток `GET /api/sessions/{id}/game/market/videos/{videoId}` отдаёт `video/mp4` только владельцу в текущем раунде после `market/video/start`.

**Мероприятия**

- Создать черновик через `PUT /api/events/{uuid}` с `revision: 0`; повторить тот же запрос — вернётся тот же черновик с `revision: 1` без дубля; изменить содержимое и повторить с тем же `id`/`revision: 0` — `409`.
- Обновить с актуальной ревизией → `revision` растёт; с устаревшей → `409` «Черновик уже изменён…».
- Опубликовать `POST /api/events/{id}/publish` с актуальной ревизией; повтор с той же ревизией возвращает черновик без новой версии; правка черновика после публикации не меняет уже опубликованную версию; новая публикация создаёт новую версию (`publishFresh` при открытии лобби — всегда).
- Удалить мероприятие: `204`, связанные сессии/версии исчезают; чужое/несуществующее → `404`.

**Лобби**

- Ведущий открывает лобби `POST /api/events/{eventId}/sessions` → `{id, code, inviteId, players: [], status: "LOBBY"}`; повторное открытие того же мероприятия возвращает ту же сессию; открытие другого мероприятия без `replaceExisting` → `409`, с `replaceExisting=true` закрывает старую сессию в той же транзакции (если новая невалидна — старая остаётся).
- Гость входит `POST /api/lobby/join` с `X-Join-Request-Id` (UUID v4) и `X-Join-Request-Secret` (Base64URL 32 байта), телом `{code, name, avatar?, inviteId?}` → `JoinResult`; повтор того же запроса после обрыва возвращает того же `playerId` и тот же `token` (не создаёт второго игрока); тот же `requestId` с другим именем → `409`; неверный `inviteId`/код → `404`; после `kick`/`leave` повтор → `410`; 31-й игрок → `409`.
- Аккаунт входит `POST /api/sessions/join` с `Authorization: Bearer` и теми же `X-Join-*` заголовками, телом `{code, avatar?, inviteId?}`; имя берётся из профиля; повторный вход возвращает ту же запись; другой аккаунт с тем же `requestId` → `409`.
- `GET /api/lobby/{id}` с `X-Player-Token`: активные игроки; без/с неверным токеном → `401`; после удаления — `{status:"KICKED", players:[]}`; после закрытия — `{status:"CLOSED", players:[]}`; истёкшее лобби → `410`.
- `POST /api/lobby/{id}/leave` → `204` (повторно тоже `204`); `POST /api/sessions/{id}/players/{playerId}/kick` → игрок исключён только в `LOBBY`; `POST /api/sessions/{id}/close` → `CLOSED`; `GET /api/sessions/active` показывает только активные сессии владельца.
- Проверка 30 игроков: конкурентные входы на последнее место — успешен ровно один (в `LobbyPostgresTest`), вручную — 30 входов, 31-й получает `409`.

**Игра (по режимам)**

Общее для всех режимов: ведущий стартует `POST /api/sessions/{id}/game/start` (нужен хотя бы один игрок, лобби не истекло); хост читает `GET /api/sessions/{id}/game`, гость — `GET /api/lobby/{id}/game` с `X-Player-Token`; все команды проверяют `roundId`/`commandId`/`expectedRevision` и возвращают актуальный снимок; повтор безопасен.

- **Квиз:** до `PREPARING` вопрос скрыт; в `OPEN` гость видит вопрос и варианты, но не правильный ответ; `POST /api/lobby/{id}/game/answer` с `{roundId, option}` (или `options` для `ALL`); повтор того же выбора — тот же `View`, другой выбор — `409`; после дедлайна/`RESULT` ответ отклоняется; `next`/`close-round` двигают раунд; `correctOption`/`correctOptions` появляются только в `RESULT`.
- **Рынок:** ставка `POST /api/lobby/{id}/game/bet` `{roundId, outcome, amount, expectedRevision}`; проверить `expectedRevision=0` для первой ставки, изменение суммы при `allowChange=true` (ревизия растёт), запрет изменения при `allowChange=false`; суммы по двум исходам не превышают баланс; ведущий `resolve` (или `reveal-preset` для пресета); при `presetOutcome` `resolve` → `409`; видео: `market/video/start` → `finished` не раньше чем через `duration_ms - 1 c` или `skip`; исход и выплаты появляются только в `RESULT`; `pool`/`marketStats` скрыты от гостя при `showPool=false`.
- **Аукцион:** `lobby/.../auction/bid` `{roundId, commandId, amount}`; первая ставка ≥ стартовой цены, следующая ≥ `minimumBid`; повтор с тем же `commandId` и теми же полями идемпотентен, с другими — `409`; для `TIMED` проверить продление при ставке в конце окна; `sessions/.../auction/close` закрывает и списывает ставку победителя один раз; для `HOST` закрытие только ведущим; `close-round` для аукциона → `409`.
- **Рулетка:** `lobby/.../roulette/bet` `{roundId, commandId, kind, number?, amount}`; `kind=NUMBER` требует число 0..36, для цветов/чётности `number=null`; min/max, свободный баланс, ≤100 ставок за раунд; повтор `commandId` идемпотентен; результат появляется в `RESULT` только сохранённый сервером; повторный показ анимации не меняет баланс.
- **Кейс:** `launchMode=AUTO` — результат после обратного отсчёта; `HOST` — `POST /api/sessions/{id}/game/case/spin` ведущим; гость видит только свой результат, ведущий — все; повторный `spin` в `RESULT` возвращает состояние без нового броска.
- **«Своя игра»:** доска `GET .../jeopardy`; выбор вопроса ведущим (`selectionMode=HOST`), голосованием (`VOTE`, автозакрытие при `ALL`, ручное `close-vote`), по очереди (`ROUND_ROBIN`); `lobby/.../jeopardy/ready` возвращает `Receipt` с позицией и повторяется тем же ответом; ответ вариантом `lobby/.../jeopardy/answer` (только текущий отвечающий), оценка ведущим `session/.../jeopardy/judge`; при неверном ответе очередь переходит следующему; `jeopardyDisplay` (презентация) не раскрывает ответ до `RESULT`.
- **Автопереход и корректировки:** `GET/PUT /api/sessions/{id}/auto-advance`; включение сбрасывает `result_at` текущего `RESULT`; корректировка `POST /api/sessions/{id}/game/adjustments` `{commandId, playerId, amount, reason}` отражается в `GET .../adjustments` и балансе; повтор того же `commandId` — идемпотентен, другой `commandId` с тем же телом — новая операция; уменьшение ниже резерва ставок → `409`.

**Презентация**

- Войти владельцем, открыть `/67-cards/sessions/{id}/display` (маршрут защищён middleware `auth`). Убедиться, что экран масштабируется в 1920×1080 без прокрутки, лобби показывает код и QR, в игре — текущий этап/доску/таймеры/итоги; длинные имена/30 игроков не ломают сетку.
- Проверить, что чужие аккаунты не могут получать данные: прямые запросы `GET /api/sessions/{id}/game` или `/display/jeopardy` под другим аккаунтом → `404`; без токена — `401`.
- Для рынка с видео: после `market/video/start` экран проигрывает ролик и по окончании отправляет `market/video/finished`; при ошибке показывает сообщение и кнопку повтора; при `RESULT` раскрывает исход только после анимации/подтверждения, как задано UI.

**Безопасность (ручная проверка)**

- Запрос к чужому мероприятию/игре/колоде возвращает `404/403`, а не данные; чужой `playerId`/`imageId`/`videoId` не даёт доступа.
- `X-Player-Token` без сессии/с токеном другой комнаты → `401`; `Authorization` от другого аккаунта на хозяйском маршруте → `404`.
- В ответах до `RESULT` отсутствуют `correctOption`, `answer`, чужие ставки/результаты; в логах backend нет токенов/паролей.
- `OPTIONS` preflight с разрешённым origin возвращает `Access-Control-Allow-Origin` и `Access-Control-Allow-Credentials: true`; с неразрешённым origin — без CORS-заголовка; `Access-Control-Max-Age: 3600`.
- Загрузка сверх лимитов/неверного типа отклоняется; повторный вход в лобби с тем же `X-Join-Request-Id`/`Secret` не создаёт дубля.

## 8.6. Что не покрыто автоматически и известные пробелы

- **CI не запускает тесты.** `.github/workflows/backend.yml` собирает backend командой `./gradlew clean build -x test` (тесты исключены), `.github/workflows/frontend.yml` выполняет только `npm ci`, `npm run lint`, `npm run generate`. Ни `node --test`, ни `nuxt typecheck`, ни backend `test` не входят в workflow деплоя. Покрытие (JaCoCo) не настроено и отчёты не формируются.
- **Без Docker интеграционные тесты молча пропускаются.** `@Testcontainers(disabledWithoutDocker=true)` и `assumeTrue` дают skipped, а не fail; зелёный `gradlew test` без Docker не означает проверку HTTP/PostgreSQL/Mongo. `GarageIntegrationTest` и `DemoIntegrationTest` пропускаются без `CARDS_TEST_GARAGE=true`.
- **Внешний PostgreSQL через `CARDS_GAME_TEST_JDBC_URL`** не заменяет Testcontainers для `AuthenticatedApiTest` и `RegistrationPostgresTest`; к тому же внешнему серверу нужен пользователь `cards_test`.
- **Нет E2E/браузерных тестов.** В `frontend` нет Playwright/Cypress/Vitest; компоненты Vue, `useApi`, плагины `00.auth-config`, `00.tuna-fetch.client`, `01.auth-refresh`, `useAuthSession` (single-flight/повторы) и вёрстка страниц автоматически не проверяются. Отдельный нагрузочный комплект `load-tests/` (k6, см. `load-tests/README.md` и `load-tests/РЕЗУЛЬТАТЫ.md`) запускается вручную и не входит в CI.
- **Frontend-покрытие узкое:** 9 файлов/33 теста проверяют `useCardDraft`, утилиты и чистую логику/автосохранение редактора игр; Vue-компоненты и браузерные сценарии не покрыты. Нет тестов на остальные composable'ы, редакторы, компоненты, доступность и адаптивность.
- **`nuxt typecheck` красный:** 4 предсуществующие ошибки (см. 8.4.3); автоматического гейта нет, поэтому новые ошибки типизации легко пропустить, если не запускать команду вручную.
- **Узкие места backend-покрытия:**
  - нет HTTP-тестов `/api/auth/refresh`, `/api/auth/logout` как контроллеров (login частично проверяется в `RegistrationPostgresTest`, refresh/logout — только сервис `RefreshTokenPostgresTest`); нет тестов на rate limit (`LobbyJoinLimiter`) и на заголовок `Retry-After`;
  - нет тестов CORS/preflight, CSRF/заголовков безопасности и `Cache-Control` большинства контроллеров (проверяется только `no-store` у `/api/users/me` в `ProfileHttpTest`);
  - нет HTTP-тестов `ImageController` (загрузка/чтение изображений колод и мероприятий), `MarketVideoController` (загрузка/поток видео): есть только юнит-тесты валидации `ImageStorageTest`/`MarketVideoStorageTest`, замоканный `GameImageControllerTest`, условный `GarageIntegrationTest` (изображения) и сценарии рынка с видео в `LobbyModesPostgresTest` без реальной загрузки MP4/ffprobe; успешный путь `ffprobe` и `cwebp` без Garage не проверяется;
  - нет тестов на фронтенд-плагин Tuna, прокси Nuxt и production-сборку (кроме curl-проверки в workflow), нет тестов на `DELETE /api/users/me` в части каскадного удаления refresh-токенов;
  - `AuctionMigrationPostgresTest` не удаляет созданную схему после теста; при внешнем PostgreSQL это оставляет схемы в тестовой БД;
  - `LobbyPostgresTest` и `GameConstructorPostgresTest` используют mock `AccessService`/`CardService` в части сценариев, поэтому связка «редактор → публикация → лобби» с реальным MongoDB проверяется только косвенно (`DemoIntegrationTest` условный, `DeckHttpTest`/`CardHttpTest` без мероприятий).
- **Устаревшие документы:** `docs/HANDBOOK.md` — историческая сводка от 27 ноября 2026 года и содержит разделы, описывающие состояние до появления живых игр/refresh-токенов/медиа (например, «мероприятия не начаты», «12/12 тестов», старые списки ошибок typecheck). Для текущего состояния ориентироваться на код, актуальные главы `docs/architecture/` и контракты `docs/design/`.
- **Нет проверки производительности в обычном наборе:** целевые 100 одновременных пользователей/30 игроков в комнате не проверяются автотестами; материалы ручных нагрузочных прогонов находятся в `load-tests/`, а статические гипотезы и ограничения — в корневом `OPTIMIZATIONS.md`.

## 8.7. Быстрые команды

```bash
# Backend: все тесты (нужен JDK 25; Docker — для интеграционных)
cd backend
./gradlew test

# Backend: точечно
./gradlew test --tests 'com.cards.modules.accounts.auth.*'
./gradlew test --tests 'com.cards.modules.games.engine.Lobby*PostgresTest'
./gradlew test --tests 'com.cards.modules.games.engine.GameConstructorPostgresTest'
./gradlew test --tests 'com.cards.modules.content.*'
./gradlew test --tests 'com.cards.modules.media.*'

# Windows PowerShell
cd backend
.\gradlew.bat test

# Backend в Docker (из корня; для Testcontainers — сокет Docker на Linux)
docker build --target build -t 67-cards-backend-test .
docker run --rm 67-cards-backend-test ./gradlew --no-daemon test
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock 67-cards-backend-test ./gradlew --no-daemon test

# Frontend
cd frontend
npm ci
node --test test/*.test.mjs
npm run lint
npx nuxt typecheck
```

Ожидаемые результаты на текущем состоянии репозитория: frontend `node --test` — 33/33 passed; `npm run lint` — exit 0; `npx nuxt typecheck` — exit 1 с четырьмя предсуществующими ошибками (см. 8.4.3); backend-тесты требуют Docker/Testcontainers.

## 8.8. Связанные разделы

- [README архитектуры](./README.md)
- [01. Продукт и контекст](./01-product-and-context.md)
- [02. Backend](./02-backend.md)
- [03. Хранилища данных](./03-data-storage.md)
- [04. Живые игры](./04-live-games.md)
- [05. Frontend](./05-frontend.md)
- [06. API и безопасность](./06-api-and-security.md)
- [07. Деплой и эксплуатация](./07-deployment-and-ops.md)
- [09. Архитектурные решения](./09-decisions.md)
- [10. Риски и развитие](./10-risks-and-roadmap.md)
- [README.md](../../README.md) — команды запуска и Docker-проверки
- [docs/HANDBOOK.md](../HANDBOOK.md), [docs/design/frontend-redesign.md](../design/frontend-redesign.md) — исторические заметки о тестировании (частично устарели)
