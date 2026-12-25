# SECURITY.md — статический аудит безопасности 67 Cards

- **Дата:** 2026-12-20
- **Ревизия:** `3f4af7a` + незакоммиченные изменения рабочего дерева
- **Тип проверки:** статический аудит исходного кода, конфигурации развёртывания, CI-workflow и проектной документации. Серверы, тесты, браузер, DAST и production-окружение не запускались.
- **Область:** backend (Spring Boot, PostgreSQL, MongoDB, Redis/Redisson, Garage/S3), frontend (Nuxt 4 + NuxtAuth + nuxt-security), развёртывание (Docker, Compose, Caddy, GitHub Actions), проектные docs.

> **Важно о рабочем дереве.** В репозитории присутствуют изменения других исполнителей:
> изменён `backend/src/main/java/com/cards/modules/games/engine/GameVersionWriter.java`, созданы
> `backend/src/main/java/com/cards/modules/games/engine/GameDraftReader.java` и
> `backend/src/main/java/com/cards/modules/demo/DemoIllustrations.java`. Эти файлы не
> изменялись и не проверялись в рамках аудита. Содержимое `credentials.env` не открывалось;
> значения реальных и примерных секретов в этом отчёте не приводятся. `SECURITY.md` — единственный
> созданный файл.

---

## 1. Методология, границы и обозначения

### 1.1. Что проверено

- **Backend:** `SecurityConfig`, `JwtConfig`, `JwtService`, `CustomUserDetailsService`, контроллеры и сервисы `/api/auth/*`, `/api/users/me`, refresh-токены, лимитер `LobbyJoinLimiter`, доступ к колодам/карточкам/мероприятиям/лобби/играм (`AccessService`, `GameService`, `LobbyService`, `PlayService`, `PlayRepository`, `MarketVideoController`, `GameImageController`, `ImageController`, `ImageStorage`, `MarketVideoStorage`), `GlobalExceptionHandler`, `CurrentUserService`, миграции `V1__baseline.sql`/`V2__unique_username.sql`, `application.properties`.
- **Frontend:** `nuxt.config.ts`, плагин `00.auth-config.ts`, `useApi.ts`, `useAuthSession.ts`, `useAppAuth.ts`, middleware `auth/auth.ts` и `auth/01.guest.ts`, хранение гостевых токенов/сессий в `join.vue` и компонентах лобби, санитизация rich-text/Markdown (`renderDoc.ts`, `markdown.ts`, `BlocksView.vue`, `AppIcon.vue`), загрузка и отображение медиа.
- **Инфраструктура и CI:** `Dockerfile`, `docker-compose.yml`, `redis.conf`, `garage.toml`, `deploy/67-cards.caddy`, `.github/workflows/backend.yml`, `.github/workflows/frontend.yml`, `.gitignore`, примеры окружения (без раскрытия значений секретов).
- **Документация:** `docs/architecture/06-api-and-security.md`, `02-backend.md`, `05-frontend.md`, `07-deployment-and-ops.md`, `08-testing.md`, `09-decisions.md`, `10-risks-and-roadmap.md`, `docs/HANDBOOK.md`, `docs/DOCKER.md`.

### 1.2. Ограничения проверки

- Не выполнялись: запуск dev/prod-серверов, `npm run generate`, `./gradlew build/test`, браузерные/Playwright-проверки, сетевые запросы, атаки на production, чтение production-секретов, проверка уязвимых версий зависимостей (SCA/CVE).
- **Production-заголовки не проверены.** В репозитории `deploy/67-cards.caddy` не задаёт CSP/HSTS/X-Frame-Options/Referrer-Policy/Permissions-Policy. `nuxt-security` работает в Nuxt dev/Node-режиме; production-статику раздаёт Caddy. Фактические заголовки внешнего Caddy или прокси (Tuna/reverse proxy) по исходникам не определить. `docs/architecture/06-api-and-security.md:412-413` прямо фиксирует эту зависимость.
- **Артефакт `frontend/.output/public` неполный/устаревший:** в нём есть `favicon.ico`, `robots.txt`, `_nuxt/`, но отсутствуют `index.html` и `200.html`. По этому каталогу нельзя судить о production-сборке и её заголовках.
- **Фактическая сетевая топология не проверена:** наличие и настройки reverse proxy (Caddy/Tuna), TLS-терминация, `X-Forwarded-For`, реальные значения `CORS_ALLOWED_ORIGINS`, `DEMO_ENABLED`, `JWT_SECRET`, `POSTGRES_*`, `GARAGE_*` в production. Предположения об этой топологии явно помечены как гипотезы.
- **Рабочее дерево содержит незакоммиченные изменения** (`GameVersionWriter.java`, `GameDraftReader.java`) — они вне области аудита.

### 1.3. Приоритеты и уверенность

**Приоритеты:**

- **Critical** — блокирует пользовательский поток, раскрывает защищённую информацию в объёме, допускающем немедленную эксплуатацию, или ведёт к необратимой ошибке. В ходе статического аудита Critical-находок не выявлено.
- **High** — серьёзная угроза безопасности/доступности без эффективного существующего контроля; требует исправления до масштабирования на production-нагрузку.
- **Medium** — заметный риск, эксплуатация зависит от условий (XSS, утечка токена, ошибка конфигурации, внешний прокси), либо защита неполна/не подтверждена.
- **Low** — ограниченный риск, гигиена кода/эксплуатации, потенциальный риск при развитии.
- **Info** — наблюдение, уточнение или расхождение документации без непосредственной уязвимости.

**Уверенность:**

- **Высокая** — подтверждено конкретными строками кода/конфигурации; поведение приложения следует из них напрямую.
- **Средняя** — логика подтверждена, но итоговое влияние зависит от непроверенной конфигурации или внешнего компонента.
- **Низкая** — гипотеза/предположение, требующее проверки; в тексте помечено отдельно.

### 1.4. Обозначения

`путь:строка` — ссылки на текущую ревизию. Строки рабочего дерева другого исполнителя не используются как доказательство. Все утверждения о production без прямого подтверждения помечены «гипотеза» или «не проверено».

---

## 2. Сводка находок

| ID | Приоритет | Находка | Уверенность | Статус |
|---|---|---|---|---|
| F-01 | **High** | Нет rate limiting и блокировки на `/api/auth/login`, `/register`, `/refresh`, `/logout` | Высокая | Подтверждено кодом |
| F-02 | **High** | Раскрытие существования email/username при регистрации через раздельные `409` | Высокая | Подтверждено кодом |
| F-03 | **Medium** | Access-JWT не отзывается при logout/смене пароля/удалении до `exp` (до 15 минут) | Высокая | Подтверждено кодом |
| F-04 | **Medium** | JWT decoder не проверяет `iss` и `aud`, используется HS256 с общим секретом | Высокая | Подтверждено кодом |
| F-05 | **Medium** | Токены в cookie без `httpOnly`; CSRF отключён; гостевые токены/сессии в web storage | Высокая | Подтверждено кодом |
| F-06 | **Medium** | В production-конфигурации Caddy не заданы CSP/HSTS/X-Frame-Options/Referrer-Policy; фактические заголовки не проверены | Средняя | Конфиг подтверждён; production — не проверено |
| F-07 | **Medium** | Смена username/email: нет проверки уникальности username перед `save()` → вероятный `500`; гонка; нет нормализации регистра/пробелов | Высокая | Подтверждено кодом; `500` — вывод из отсутствия обработчика |
| F-08 | **Medium** | CORS: `allowCredentials=true`, `allowedHeaders=*`, origins из env; риск при ошибке конфигурации | Средняя | Дизайн подтверждён; env не проверен |
| F-09 | **Medium** | `LobbyJoinLimiter`: in-memory, ключ `getRemoteAddr()`, нет `forward-headers-strategy`; 6-значный код лобби защищён только им | Средняя | Код подтверждён; эффект за прокси — гипотеза |
| F-10 | **Medium** | `GlobalExceptionHandler` возвращает сырой `getMessage()` для 401/403/404/409 | Высокая | Подтверждено кодом |
| F-11 | **Medium** | Медиа: недоверенные файлы обрабатываются ImageIO/cwebp/ffprobe; нет квот и очистки Garage | Средняя | Лимиты подтверждены; парсеры/квоты — по docs |
| F-12 | **Medium** | Не enforced лимит 1000 карточек и не валидируются размеры `ContentBlock` | Высокая | Подтверждено кодом и docs |
| F-13 | **Low** | Публичные колоды доступны по `deckId` без rate limit; внутренние поля (`ownerId`) не скрываются | Средняя | Подтверждено docs/кодом доступа |
| F-14 | **Low** | `logging.level.com.cards=DEBUG` в `application.properties`; фактический вывод логов не проверялся | Высокая (конфиг) | Секреты в коде не логируются |
| F-15 | **Low** | `credentials.env.example` с предзаполненными примерными секретами; CI передаёт `credentials.env`; нет secret-scanning | Высокая | Значения не раскрывались |
| F-16 | **Low** | `Dockerfile`: JVM запускается от root, нет `HEALTHCHECK` | Высокая | Подтверждено кодом |
| F-17 | **Info** | Демо-режим (`DemoData`) активен только при `DEMO_ENABLED=true` и требует пароль 8–72; проверить выключенность в production | Высокая | Конфигурация production не проверена |
| F-18 | **Info** | CI не запускает backend-тесты и frontend-проверки кроме lint/generate; E2E/security-тестов нет | Высокая | Подтверждено workflow и docs |

### 2.1. Подтверждённые положительные контроли

Их следует сохранить при исправлениях:

- Refresh-токены хранятся только как SHA-256-хеши, ротируются в транзакции с `SELECT ... FOR UPDATE`; повторное предъявление ротированного/отозванного токена отзывает всю семью; при смене пароля отзываются все refresh-токены пользователя (`RefreshTokenService.java:21-22,49-119`; `UserService.java:69-73`). Refresh-токены удаляются каскадом при удалении пользователя (`V1__baseline.sql:2378-2387`).
- Регистрация и смена email проверяют уникальность; гонка регистрации обрабатывается по SQLState `23505` (`AuthService.java:37-69`; `V2__unique_username.sql`; `RegistrationPostgresTest`).
- Ответы аутентификации не раскрывают существование аккаунта при неверном пароле (общее `401 «Неправильный логин или пароль»`), `passwordHash` не сериализуется в `UserResponse`, refresh-токен возвращается только в `LoginResponse` (`GlobalExceptionHandler.java:20-23`; `docs/architecture/06-api-and-security.md:458`).
- `UpdateProfileRequest` и `BcryptSha256PasswordEncoder` очищают временные буферы паролей; `UpdateProfileRequest` не имеет раскрывающего `toString()`; поля `password`/`currentPassword` помечены `WRITE_ONLY` (`UpdateProfileRequest.java:21-43`; `ProfileController.java:33-48`; `UpdateProfileRequestTest`).
- Клиент API отправляет `credentials: 'omit'`, access-токен передаётся вручную в `Authorization`; refresh выполняется single-flight, чтобы параллельные запросы не предъявляли один refresh-токен (`useApi.ts:26,38-77`; `useAuthSession.ts:2-3,38-51`).
- CSRF отключён осознанно: API не использует автоматически отправляемые cookie как аутентификацию; это снижает классический CSRF-риск, но не устраняет риск XSS (см. F-05).
- `SameSite=Lax` задан для обеих cookie, `Secure` выставляется на HTTPS плагином `00.auth-config.ts` (`nuxt.config.ts:58-74`; `00.auth-config.ts:13-20`).
- Секретные ответы игр скрыты до `RESULT`/раскрытия (правильные ответы, чужие ставки, результаты кейса, пул рынка); доступ к изображениям/видео проверяется на каждом чтении по владельцу/токену/фазе (`PlayViewReader`, `JeopardyViewReader`, `MarketMode`/`PlayRepository`, `GameImageController`, `MarketVideoController`; `docs/architecture/06-api-and-security.md:432-451`).
- Медиа ограничены по размеру/типу/длительности, обрабатываются с таймаутами и семафором на 2 операции; временные файлы удаляются в `finally` (`ImageStorage.java:38-40,55-110`; `MarketVideoStorage.java:34-35,47-59,68-74`).
- Чувствительные ответы лобби/профиля отдаются с `Cache-Control: no-store` (`ProfileHttpTest`; `LobbyController.java:79-100`).
- Наряду с frontend-санитизацией `v-html` получает только результат `DOMPurify.sanitize` (`renderDoc.ts:14-19`; `markdown.ts:10-13`; `BlocksView.vue:8-53`); `AppIcon.vue:100` выводит статическую карту иконок.
- Инфраструктурные порты PostgreSQL, MongoDB, Redis, Garage и backend в `docker-compose.yml` опубликованы только на `127.0.0.1` (`docker-compose.yml:8,20,39,65,82`); `credentials.env` исключён из git (`.gitignore`), на сервере ставится с правами `600` (`.github/workflows/backend.yml:125`).

---

## 3. Детальные находки

### F-01 (High) — Нет ограничения частоты и блокировки на аутентификацию

- **Расположение:** `backend/src/main/java/com/cards/modules/accounts/auth/AuthController.java:23-43`; `backend/src/main/java/com/cards/modules/accounts/auth/AuthService.java:49-103`; `backend/src/main/java/com/cards/bootstrap/SecurityConfig.java:28`.
- **Доказательство:** `AuthController` принимает `/api/auth/register`, `/login`, `/refresh`, `/logout` без какого-либо лимитера. `SecurityConfig.java:28` разрешает `/api/auth/**` без аутентификации. Единственный лимитер в проекте — `LobbyJoinLimiter` — вызывается только в `LobbyController.java:67,75` для `/api/lobby/join` и `/api/sessions/join` (`LobbyJoinLimiter.java:10-33`). В `AuthService.register` пароль хешируется на каждый запрос после проверки уникальности (`AuthService.java:55`), а `login` вызывает `AuthenticationManager.authenticate` с bcrypt-проверкой (`AuthService.java:78-80`). Отсутствие лимитов подтверждено документацией: `docs/architecture/06-api-and-security.md:428,463`.
- **Предусловия:** публичный доступ к `/api/auth/*`; злоумышленник может отправлять произвольное число запросов (без ограничений на уровне reverse proxy/Caddy, которые в репозитории не описаны).
- **Влияние:** перебор паролей и credential stuffing через `/login`; массовая регистрация и заполнение БД через `/register`; CPU/память-нагрузка на bcrypt (каждый запрос логина/регистрации — дорогое хеширование), что при 4 ядрах/6 ГБ RAM на целевом сервере облегчает DoS; шумный перебор refresh-токенов; отсутствие lockout/аудита неуспешных входов. Отдельно `/register` позволяет злоупотреблять таймингом и enumeration (см. F-02).
- **Рекомендация:** ввести распределённые лимиты (Redis/Redisson) для `/api/auth/login`, `/register`, `/refresh`, `/logout`: по IP и по нормализованному идентификатору (email/username) с несколькими окнами (burst + длинное), прогрессивной задержкой и временной блокировкой после серии неудач; отдельный более строгий лимит на регистрацию. Учитывать `X-Forwarded-For` только от доверенного прокси; настроить `server.forward-headers-strategy` осознанно. Добавить единые ответы `429` с `Retry-After`, журналирование событий безопасности (без паролей/токенов), мониторинг. Для дорогого bcrypt можно ограничить конкурентность (семафор/очередь) и увеличить cost только после появления лимитов.
- **Тесты:** HTTP-тесты: N+1 попытка login/register/refresh с одного IP/идентификатора → `429` и `Retry-After`; раздельные счётчики по IP и аккаунту; сброс окна; поведение за прокси; отсутствие влияния на успешный вход в пределах лимита. Сейчас таких тестов нет (`docs/architecture/08-testing.md:394-395`).
- **Уверенность:** высокая.

### F-02 (High) — Раскрытие существования email/username через раздельные ответы регистрации

- **Расположение:** `backend/src/main/java/com/cards/modules/accounts/auth/AuthService.java:26-27,37-47,52,64-68`; `backend/src/main/java/com/cards/commons/web/GlobalExceptionHandler.java:13-18`.
- **Доказательство:** при регистрации проверяются и email, и username (`AuthService.java:52`), причём для каждого случая выбрасывается отдельное `IllegalArgumentException` с текстом «Этот адрес уже зарегистрирован» или «Этот никнейм уже зарегистрирован» (`AuthService.java:26-27,39-46`). Гонка уникальности также разрешается в конкретное сообщение (`AuthService.java:60-68`). `GlobalExceptionHandler.java:13-18` возвращает `409 Conflict` с `exception.getMessage()`. Тесты `RegistrationHttpTest` и `RegistrationPostgresTest` закрепляют это поведение. Документация сама признаёт раскрытие email (`docs/architecture/06-api-and-security.md:361,458`), а `docs/architecture/06:464` устаревше утверждает, что username не уникален (см. раздел 4).
- **Предусловия:** открытый эндпоинт регистрации; отсутствие строгого rate limiting (F-01) и подтверждения email/капчи.
- **Влияние:** злоумышленник может массово проверять, зарегистрирован ли конкретный email или username; это упрощает фишинг, credential stuffing, таргетированные атаки и составление списка пользователей. Факт различия сообщений также облегчает автоматический перебор. Для `login` сообщение общее (`GlobalExceptionHandler.java:20-23`), но это не компенсирует регистрацию.
- **Рекомендация:** минимизировать различия: возвращать единый ответ для занятого email и username (например, общий `409` без указания, какой атрибут занят), либо перейти на асинхронный/неотличимый ответ с подтверждением email; выровнять тайминг и объём работы (сейчас при занятом email хеширование не выполняется, а при свободном выполняется). В любом случае добавить rate limiting/капчу и мониторинг перебора. Изменение ответа потребует обновить `RegistrationHttpTest` и описание API в `docs/architecture/06`.
- **Тесты:** для занятого email, занятого username и занятой пары — одинаковый статус и одинаковое тело; отсутствие различий по времени в пределах допустимого допуска; тест гонки `23505` возвращает тот же общий ответ.
- **Уверенность:** высокая.

### F-03 (Medium) — Access-JWT не отзывается до истечения срока

- **Расположение:** `backend/src/main/java/com/cards/modules/accounts/auth/JwtService.java:22,27-43`; `backend/src/main/java/com/cards/modules/accounts/auth/AuthController.java:39-43`; `backend/src/main/java/com/cards/modules/accounts/auth/AuthService.java:100-103`; `backend/src/main/java/com/cards/modules/accounts/auth/RefreshTokenService.java:56-61`; `backend/src/main/java/com/cards/modules/accounts/profile/UserService.java:69-73,85-91`; `backend/src/main/java/com/cards/bootstrap/SecurityConfig.java:23-44`.
- **Доказательство:** access-токен подписывается с `exp = now + accessTokenTtl` (по умолчанию 15 минут, `JwtService.java:22,32-39`). `/logout` отзывает только refresh-семью (`AuthService.java:100-103` → `RefreshTokenService.revokeFamily`), access-JWT нигде не хранится и не проверяется на отзыв. При смене пароля отзываются только refresh-токены (`UserService.java:69-72`). При удалении аккаунта refresh-токены удаляются каскадом FK, а access-JWT остаётся криптографически валидным до `exp`. `CurrentUserService.java:34-39` загружает пользователя по `uid`, поэтому многие бизнес-маршруты после удаления получат `NotFoundException`, но это не отзыв токена и не защищает маршруты, не обращающиеся к БД. Аналогичный риск зафиксирован в `docs/HANDBOOK.md:1106-1113` и `docs/architecture/06:462`.
- **Предусловия:** злоумышленник получил access-токен (утечка из браузера, XSS, перехват, лог); пользователь вышел из аккаунта, сменил пароль или удалил аккаунт.
- **Влияние:** украденный access-токен продолжает работать для авторизации запросов до истечения TTL (до 15 минут), даже после logout/смены пароля/удаления аккаунта. Для удалённого аккаунта часть маршрутов вернёт `404`, но до истечения токена возможны обращения к любым эндпоинтам, которые проверяют только подпись/срок JWT.
- **Рекомендация:** добавить `jti` и/или `token_version`/`security_stamp`; при logout, смене пароля, удалении аккаунта и отзыве семьи инвалидировать access-токены (denylist по `jti` в Redis с TTL до `exp` или проверка версии пользователя в `CurrentUserService`/фильтре). Сохранить короткий TTL; для высокочувствительных операций проверять отзыв. После удаления пользователя возвращать единый `401` на всех защищённых маршрутах.
- **Тесты:** после logout старый access-токен отклоняется `401`; после смены пароля — `401`; после удаления аккаунта все защищённые маршруты дают единый `401`/`404`; refresh-токены при этом не работают (уже покрыто `RefreshTokenPostgresTest`).
- **Уверенность:** высокая.

### F-04 (Medium) — JWT не проверяет issuer/audience и использует HS256 с общим секретом

- **Расположение:** `backend/src/main/java/com/cards/bootstrap/JwtConfig.java:24-29,40-42`; `backend/src/main/java/com/cards/modules/accounts/auth/JwtService.java:32-43`.
- **Доказательство:** `JwtService` устанавливает `issuer("cards-api")`, `uid`, `role` и подписывает HS256 (`JwtService.java:32-41`), но `JwtConfig.java:40-42` создаёт `NimbusJwtDecoder.withSecretKey(jwtSecretKey).macAlgorithm(MacAlgorithm.HS256).build()` без `JwtValidators`/проверки `iss` и без `aud`. Секрет — общий симметричный ключ из `app.jwt.secret`; требование длины ≥32 байт после Base64-декодирования проверяется (`JwtConfig.java:24-29`), но ротации/`kid` нет. `SecurityConfig.java:70-76` доверяет claim `role` из токена без дополнительной проверки.
- **Предусловия:** тот же секрет используется другим сервисом/окружением, либо секрет скомпрометирован; либо ожидается, что токены сторонних сервисов с `uid`/`role` не будут приниматься.
- **Влияние:** отсутствие `iss`/`aud` создаёт риск «путаницы ролей» между сервисами: токен, выпущенный другим компонентом с тем же ключом, может быть принят как токен 67 Cards. При компрометации симметричного секрета злоумышленник может подделывать access-токены с произвольными `uid`/`role`. Симметричный ключ должен быть доступен и сервису-верификатору, и сервису-эмитенту, что расширяет поверхность компрометации. Фактическое использование секрета другими сервисами не проверено.
- **Рекомендация:** включить валидацию `iss` (`JwtValidators.createDefaultWithIssuer("cards-api")`), добавить `aud` (например, `67-cards-api`) и проверять его в decoder; рассмотреть асимметричные ключи (ES256/RS256) с приватным ключом только у эмитента и публичным у верификатора; настроить ротацию/`kid`; убедиться, что `JWT_SECRET` уникален для 67 Cards и не переиспользуется.
- **Тесты:** токен с неверным `iss` → `401`; с отсутствующим/неверным `aud` → `401`; просроченный/неверно подписанный → `401`; валидный токен с текущим `iss`/`aud` принимается.
- **Уверенность:** высокая (отсутствие проверок подтверждено кодом); практическая эксплуатация зависит от использования ключа другими сервисами — не проверено.

### F-05 (Medium) — Токены в cookie без `httpOnly`; CSRF отключён; гостевые токены и сессии в web storage

- **Расположение:** `frontend/nuxt.config.ts:58-74,80-85`; `frontend/app/plugins/00.auth-config.ts:13-20`; `frontend/app/composables/api/useApi.ts:18-26,38-77`; `backend/src/main/java/com/cards/bootstrap/SecurityConfig.java:26`; `frontend/app/pages/join.vue:47-49,58-65,78-90,108-110,127,136,196,208-223`; `frontend/app/components/lobby/ScoreAdjustments.vue:20-35,63-70`; `frontend/app/composables/content/useGameDrafts.ts:23,31-44,73-77`.
- **Доказательство:** `nuxt.config.ts:58-74` задаёт для access/refresh cookie только `sameSiteAttribute: 'lax'`, `maxAgeInSeconds` и имена; `httpOnly` не задан. Плагин `00.auth-config.ts:13-20` выставляет имена `67cards.token`/`67cards.refresh` и `secureCookieAttribute` на HTTPS, но не `httpOnly`. CSRF отключён и на backend (`SecurityConfig.java:26`), и в `nuxt-security` (`nuxt.config.ts:80-82`). Клиент шлёт запросы с `credentials: 'omit'` и вручную добавляет `Authorization` (`useApi.ts:26,38-45`), поэтому cookie-аутентификация API не используется; классический CSRF через cookie ограничен, но при XSS токены доступны JavaScript. Дополнительно гостевой токен/секрет входа и сохранённые сессии лобби хранятся в `sessionStorage`/`localStorage` (`join.vue:47-49,127,136`), а ожидающие корректировки — в `sessionStorage` (`ScoreAdjustments.vue:20-35`), черновики игр — в `localStorage` (`useGameDrafts.ts:23,31-44`). CSP `nuxt-security` задаёт только `img-src`/`media-src` (`nuxt.config.ts:80-85`), а в production его применение не подтверждено (F-06).
- **Предусловия:** наличие XSS/внедрения скрипта на origin фронтенда (или вредоносного расширения/компрометации зависимости) либо доступ к браузеру в момент активной сессии.
- **Влияние:** при XSS злоумышленник читает access/refresh-cookie (нет `httpOnly`) и web storage, получает долгоживущую refresh-сессию (30 дней) и гостевые токены, может действовать от имени пользователя и в лобби. Даже короткий access-TTL не защищает, пока refresh доступен. Отключённый CSRF сам по себе не создаёт уязвимость при `Authorization`-аутентификации, но снижает защиту, если в будущем появится cookie-аутентификация. `SameSite=Lax` снижает cross-site отправку cookie, но не защищает от XSS на том же origin.
- **Рекомендация:** пересмотреть хранение refresh-токена: `HttpOnly; Secure; SameSite=Lax/Strict` cookie, выдаваемая backend/BFF, с CSRF-токеном/проверкой Origin для refresh/logout, access-токен — в памяти или тоже в HttpOnly-cookie; при сохранении статического SPA без BFF оценить компромисс и как минимум сократить срок refresh, очищать web storage при выходе и не хранить долгоживущие секреты в `localStorage` (гостевые — в `sessionStorage` с TTL и очисткой). Включить строгий CSP (см. F-06), санитизацию (уже есть `DOMPurify`) и проверить отсутствие XSS-векторов на всех страницах. Если cookie остаются читаемыми JS, зафиксировать остаточный риск в docs и добавить мониторинг.
- **Тесты:** проверка фактических атрибутов `Set-Cookie` (`HttpOnly`, `Secure`, `SameSite`, `Path`, `Max-Age`); тест, что токены не читаются из `document.cookie` (после перехода на HttpOnly); проверка CSP-заголовков; проверка очистки storage при logout/истечении; XSS-проверки санитизации.
- **Уверенность:** высокая по конфигурации; фактические ответы `/api/auth/login` и `/refresh` не проверялись (нет запуска сервера). В `docs/architecture/06:466` и `docs/HANDBOOK.md:1110-1113` этот риск также признан.

### F-06 (Medium) — Production-заголовки безопасности не заданы в Caddy; фактические заголовки не проверены

- **Расположение:** `deploy/67-cards.caddy:1-17`; `frontend/nuxt.config.ts:80-85`; `docs/architecture/06-api-and-security.md:412-413,469`.
- **Доказательство:** `deploy/67-cards.caddy` содержит только `redir`, `root`, `encode zstd gzip`, `handle_path /_nuxt/*`, `Cache-Control "no-cache"` и `try_files`. Заголовки `Content-Security-Policy`, `Strict-Transport-Security`, `X-Content-Type-Options`, `X-Frame-Options`/`frame-ancestors`, `Referrer-Policy`, `Permissions-Policy` в конфигурации отсутствуют. `nuxt-security` настроен в `nuxt.config.ts:39,80-85` и генерирует CSP для dev/Node-режима Nuxt, но production-статику раздаёт Caddy; backend также не добавляет глобальных security-заголовков (`docs/architecture/06:413`). Документация прямо говорит, что фактические заголовки зависят от конфигурации Caddy/сервера и требуют проверки (`docs/architecture/06:412-413`). Файл `deploy/67-cards.caddy` предназначен для импорта в HTTPS-блок внешнего Caddy; его окружение не проверялось.
- **Предусловия:** production-статика обслуживается именно конфигурацией из репозитория без дополнительных заголовков на внешнем Caddy/reverse proxy/Tuna.
- **Влияние:** отсутствие CSP увеличивает последствия XSS (в сочетании с F-05 — кража refresh-токенов); отсутствие HSTS допускает downgrade-атаки/SSL-stripping при первом заходе; отсутствие `X-Content-Type-Options: nosniff` и `Referrer-Policy` повышает риск MIME-sniffing и утечки URL в Referer; отсутствие `frame-ancestors`/`X-Frame-Options` оставляет clickjacking (особенно для авторизованных экранов и экрана лобби). Для shared display и игровых экранов clickjacking/клики могут быть значимы.
- **Рекомендация:** добавить security-заголовки на уровне Caddy (в месте, где реально раздаётся статика): строгий CSP с учётом blob-изображений/видео (`default-src 'self'`, `script-src 'self'`, `style-src 'self' 'unsafe-inline'` при необходимости, `img-src 'self' data: blob:`, `media-src 'self' blob:`, `connect-src 'self' https://backend-ssnagin.ssngn.ru`, `frame-ancestors 'none'`), `Strict-Transport-Security: max-age=...; includeSubDomains` (после проверки всех поддоменов), `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin` (или строже), `Permissions-Policy`. Убедиться, что заголовки не дублируются/не конфликтуют с `nuxt-security`; проверить реальные ответы через `curl -I` на production-домене и на `/67-cards/`.
- **Тесты:** интеграционный/дымовой тест `curl -I` в CI/на staging для `/67-cards/`, HTML и `_nuxt/*`; проверка наличия CSP/HSTS/nosniff/Referrer-Policy; отсутствие `unsafe-eval`; проверка, что CSP не ломает загрузку blob-медиа.
- **Уверенность:** средняя/высокая по конфигурации; production не проверен — заголовки могут добавляться внешним Caddy/Tuna, чего в репозитории не видно.

### F-07 (Medium) — Несогласованная уникальность и нормализация идентификаторов профиля/входа

- **Расположение:** `backend/src/main/java/com/cards/modules/accounts/profile/UserService.java:32-79`; `backend/src/main/java/com/cards/modules/accounts/persistence/Users.java:21-25,54-57`; `backend/src/main/resources/db/migration/V2__unique_username.sql`; `backend/src/main/java/com/cards/commons/web/GlobalExceptionHandler.java:11-50`; `backend/src/main/java/com/cards/modules/accounts/auth/RegisterRequest.java:8-21`; `backend/src/main/java/com/cards/modules/accounts/auth/AuthService.java:49-57`; `backend/src/main/java/com/cards/modules/accounts/auth/CustomUserDetailsService.java:21-25`; `backend/src/main/java/com/cards/modules/accounts/auth/LoginRequest.java:6-10`; `backend/src/main/java/com/cards/modules/accounts/profile/UpdateProfileRequest.java:11-18`.
- **Доказательство:**
  1. **Смена username не проверяет уникальность.** В `UserService.updateProfile` username меняется в `UserService.java:51-58` через `user.changeProfile(...)` без `existsByUsername`, затем вызывается `userRepository.save(user)` (`UserService.java:75`). В БД ограничение `users_username_key UNIQUE(username)` добавлено миграцией `V2__unique_username.sql`. При нарушении ограничения Spring выбрасывает `DataIntegrityViolationException`, но в `GlobalExceptionHandler` нет обработчика для него (обрабатываются `IllegalArgumentException`, `AuthenticationException`, `InvalidRefreshTokenException`, `NotFoundException`, `AccessDeniedException`, `MethodArgumentNotValidException`). Та же схема для email: проверка `existsByEmail` (`UserService.java:64`) и последующий `save` не атомарны; гонка между проверкой и записью даёт то же необработанное исключение. В `Users.java:24-25` у `username` нет `unique = true` в JPA-аннотации, хотя в БД ограничение есть (см. раздел 4).
  2. **Коллизия email/username при входе.** При регистрации проверяются только отдельные колонки: `existsByEmail(email)` и `existsByUsername(username)` (`AuthService.java:37-46`). `RegisterRequest.java:14-16` не запрещает username в формате email и не требует синтаксиса ника. Поэтому один аккаунт может иметь email `x`, а другой — username `x` (или строку, совпадающую с чужим email). Вход ищет сначала `findByEmail(identifier)`, затем `findByUsername(identifier)` (`CustomUserDetailsService.java:21-25`), поэтому идентификатор `x` всегда разрешается в аккаунт с email `x`; второй аккаунт не может войти по своему username и может быть введён в заблуждение.
  3. **Нет нормализации.** Email при регистрации, входе и смене не обрезается и не приводится к нижнему регистру (`RegisterRequest.java:8-12`; `AuthService.java:49-57`; `UserService.java:36-38,63-68`). Username при регистрации/смене обрезается `.strip()` (`AuthService.java:52,57`; `UserService.java:52`), но при входе `LoginRequest.username` передаётся как есть (`AuthService.java:78-80`; `CustomUserDetailsService.java:21-25`). В коде используется точное сравнение; фактическая коллация PostgreSQL в рамках аудита не проверялась. Email `User@Example.com` и `user@example.com` могут стать разными аккаунтами; пробелы в начале/конце email отклоняются валидацией `@Email`, но не нормализуются явно.
- **Предусловия:** аутентифицированный пользователь меняет username/email (для п. 1); регистрация выбирает email/username, коллидирующие с другими полями, или email в другом регистре (для п. 2–3).
- **Влияние:** при смене username на занятый или при гонке email пользователь получает необработанную ошибку `500` вместо понятного `409`; возможны шум в логах/непредсказуемый ответ. Коллизия email/username приводит к невозможности входа для одного из пользователей и к путанице идентификаторов. Регистрозависимые дубли email создают дубли аккаунтов, усложняют поддержку и могут использоваться для обхода проверок уникальности.
- **Рекомендация:** проверять `existsByUsername` при смене профиля, а ограничение БД оставить окончательной защитой; добавить в `GlobalExceptionHandler` обработчик `DataIntegrityViolationException`/SQLState `23505` с `409` и общим сообщением (аналогично `AuthService.register`), либо проверять и обрабатывать конфликт в `UserService`. Нормализовать email (trim + lower-case/casefold) до проверки и сохранения во всех трёх сценариях; username — trim при регистрации, входе и смене. Запретить username, совпадающий с email или имеющий формат email; проверять уникальность в пространстве обеих колонок (или ввести единый `login`-идентификатор). В JPA пометить `username` как `unique = true` для согласованности со схемой. Добавить тесты на занятые username/email, гонки, разный регистр, пробелы и коллизию email/username.
- **Тесты:** `ProfileHttpTest` (сейчас не покрывает смену username на занятый; проверить и добавить), `UserServiceTest`, `RegistrationHttpTest`, `RegistrationPostgresTest`, `AuthServiceLoginTest`. Новые: `PATCH /api/users/me` с занятым username → `409`; гонка двух смен → один `200`, один `409`; вход по email в другом регистре; вход по username, совпадающему с чужим email; вход по username с пробелами.
- **Уверенность:** высокая по отсутствию проверок и необработанному исключению (статус `500` — вывод из отсутствия обработчика; фактический ответ Spring не проверялся). Практическая эксплуатация коллизии зависит от пользовательских данных.

### F-08 (Medium) — Широкая CORS-конфигурация с `allowCredentials=true` и `allowedHeaders=*`

- **Расположение:** `backend/src/main/java/com/cards/bootstrap/SecurityConfig.java:52-67`; `backend/src/main/resources/application.properties:23`; `docker-compose.yml:99`; `.github/workflows/backend.yml:49-53`.
- **Доказательство:** `CorsConfiguration` получает origins из `app.cors.allowed-origins` (`SecurityConfig.java:53-56`), разрешает методы `GET, POST, PUT, PATCH, DELETE, OPTIONS` (57), заголовки `*` (58), `allowCredentials = true` (59) и кэширование preflight на 3600 секунд (62). В `application.properties:23` и `docker-compose.yml:99` заданы значения по умолчанию, включая локальные адреса и production-домены; workflow добавляет `https://ssnagin.ssngn.ru` (`backend.yml:49-53`). Фактическое значение `CORS_ALLOWED_ORIGINS` в production не проверялось. Тестов CORS/preflight нет (`docs/architecture/08-testing.md:395`).
- **Предусловия:** ошибка конфигурации (добавление недоверенного origin, `http://`-origin, wildcard в окружении, лишний домен Tuna/туннеля) либо компрометация разрешённого origin/поддомена.
- **Влияние:** CORS — основная браузерная граница. При попадании атакующего origin в список он сможет читать ответы API для пользователей, у которых браузер отправит учётные данные. Сейчас фронтенд использует `credentials: 'omit'` и ручной `Authorization` (`useApi.ts:26,44-45`), поэтому автоматическая отправка cookie с cross-origin запросов не происходит; но `allowCredentials=true` избыточен и опасен при будущем переходе на cookie, а `allowedHeaders=*` расширяет preflight. `maxAge=3600` означает, что ошибочно добавленный origin останется разрешённым в кэше браузера до часа после исправления. Для `Authorization`-заголовка `allowCredentials` не требуется.
- **Рекомендация:** установить `allowCredentials=false`, пока API не использует cookie-аутентификацию; явно перечислить разрешённые заголовки (`Authorization`, `Content-Type`, `X-Player-Token`, `X-Join-Request-Id`, `X-Join-Request-Secret`, `tuna-skip-browser-warning` при необходимости) и методы; валидировать origins при старте (только `https://`, точное совпадение, без wildcard и без локальных адресов в production-профиле); уменьшить `maxAge`; покрыть preflight-тестами положительный и отрицательный сценарии.
- **Тесты:** `OPTIONS` с разрешённым origin → `Access-Control-Allow-Origin` и корректные методы/заголовки; с неразрешённым → без CORS-заголовка; проверить отсутствие `Allow-Credentials: true` после исправления; тест конфигурации для production-profile.
- **Уверенность:** средняя (дизайн подтверждён; фактический env production не проверен).

### F-09 (Medium) — `LobbyJoinLimiter`: только память процесса, ключ `getRemoteAddr()`, не настроены доверенные прокси

- **Расположение:** `backend/src/main/java/com/cards/modules/games/engine/LobbyJoinLimiter.java:10-33`; `backend/src/main/java/com/cards/modules/games/api/LobbyController.java:61-77`; `backend/src/main/resources/application.properties`; `docs/architecture/06-api-and-security.md:427`.
- **Доказательство:** `LobbyJoinLimiter` хранит `HashMap<String,Integer> requestsByClient` и `totalRequests` в памяти одного процесса, синхронизируется на методе и сбрасывает окно каждые 60 секунд (`LobbyJoinLimiter.java:11-33`). Лимиты: 60 запросов в минуту на `clientAddress` и 1200 в минуту суммарно (12–13). `LobbyController.java:67,75` передаёт `HttpServletRequest.getRemoteAddr()`. В проверенной конфигурации `application.properties` не задан `server.forward-headers-strategy`. Документация подтверждает: при работе через reverse proxy без настройки доверенных заголовков `getRemoteAddr()` вернёт адрес прокси, и лимит «на адрес» станет общим (`docs/architecture/06:427`). Лимитер применяется только к `POST /api/lobby/join` и `POST /api/sessions/join`; коды входа короткие (6-значные по коду/документации), а иных ограничений на перебор кодов/приглашений нет.
- **Предусловия:** публичный доступ к `/api/lobby/join` или `/api/sessions/join`; наличие reverse proxy (Caddy/Tuna), что является типичной production-топологией, но в рамках аудита не проверялось; либо несколько экземпляров/частые перезапуски backend.
- **Влияние:**
  - за reverse proxy все клиенты могут делить один счётчик 60/мин → легитимные игроки получают `429` при массовом входе, а один атакующий может исчерпать общий лимит (локальная DoS);
  - счётчики сбрасываются при перезапуске и не разделяются между экземплярами;
  - 6-значный код входа защищён только этим лимитом; при распределении запросов по нескольким IP или при обходе лимитера возможен перебор кодов/приглашений; отсутствие отдельного лимита по коду/комнате и задержки после неудач;
  - при отсутствии ограничения на `GET /api/lobby/{id}` и игровые действия остаётся нагрузка на чтение/поллинг (это отмечено в docs как отдельный вопрос).
- **Рекомендация:** настроить доверенные прокси и корректное извлечение клиентского IP (`server.forward-headers-strategy`/`ForwardedHeaderFilter` или ручной разбор `X-Forwarded-For` только от доверенного прокси); перенести лимиты в Redis/Redisson (общий для экземпляров), ключи — IP + хэш кода/приглашения + идентификатор запроса; ужесточить лимит на неуспешные попытки входа в конкретную комнату с backoff; ограничить частоту GET/игровых действий; добавить метрики/алерты и тесты, включая сценарий за прокси и несколько инстансов.
- **Тесты:** `LobbyJoinLimiter` unit-тесты (окно, лимит клиента/общий, сброс); HTTP-тесты `429` + `Retry-After`; тест с `X-Forwarded-For` от доверенного/недоверенного прокси; тест распределённого лимита при двух экземплярах.
- **Уверенность:** высокая по коду; эффект разделяемого лимита за прокси — обоснованная гипотеза (зависит от фактической топологии, которая не проверена).

### F-10 (Medium) — Сырые сообщения исключений в ответах API

- **Расположение:** `backend/src/main/java/com/cards/commons/web/GlobalExceptionHandler.java:13-38`; `backend/src/main/java/com/cards/modules/games/api/LobbyController.java:91-96`; `backend/src/main/java/com/cards/modules/accounts/profile/ProfileController.java:51-54`; `backend/src/main/java/com/cards/modules/accounts/profile/CurrentUserService.java:37-42`; `backend/src/main/java/com/cards/modules/content/access/AccessService.java:17-26`.
- **Доказательство:** `GlobalExceptionHandler` возвращает `exception.getMessage()` для `IllegalArgumentException` (409), `InvalidRefreshTokenException` (401), `NotFoundException` (404) и `AccessDeniedException` (403). `LobbyController` аналогично возвращает `failure.getMessage()` для `LobbyException` (включая 429), `ProfileController` — сообщение `InvalidProfile` (400). В сообщениях встречаются внутренние идентификаторы: `CurrentUserService.java:38` — числовой `userId`, `CurrentUserService.java:42` — email из `authentication.getName()`, `AccessService.java:19` — `deckId`, а также сообщения с именами сущностей/полей. Валидационные ошибки содержат имя поля и сообщение аннотации (400) — это ожидаемая пользовательская информация. Стек-трейсы/SQL в ответах не обнаружены: `ErrorResponse` содержит только `message`, а Spring Boot по умолчанию не включает stacktrace/message.
- **Предусловия:** любой клиент, способный вызвать соответствующее исключение (например, запросить несуществующий `deckId` или удалённый аккаунт с валидным токеном).
- **Влияние:** раскрытие внутренних идентификаторов (email, числовые userId, deckId) и деталей реализации; упрощает перебор/связывание сущностей, снижает качество сообщений об ошибках и создаёт риск случайного раскрытия чувствительных данных при будущих исключениях. Само по себе не даёт прямой компрометации, но усиливает enumeration (F-02) и создаёт непредсказуемый контракт API.
- **Рекомендация:** ввести стабильные коды ошибок (`errorCode`) и общие сообщения для клиента; детали и корреляционный ID писать в серверный лог; не возвращать `exception.getMessage()` для `NotFoundException`, `AccessDeniedException`, `IllegalArgumentException` и `InvalidRefreshTokenException` (например, для неверного refresh — единое «Сессия истекла»); для валидации оставить только безопасные сообщения; отдельно проверить сообщения `LobbyException`/`InvalidProfile`. Убедиться, что `server.error.include-stacktrace/message` выключены в production.
- **Тесты:** ответы 401/403/404/409 не содержат `userId`, email, `deckId`, SQL, имён классов и stacktrace; стабильные коды ошибок; для неверного refresh — единый текст; существующие тесты `ProfileHttpTest`/`RegistrationHttpTest` обновить под новый формат.
- **Уверенность:** высокая по коду; реальные production-ответы не проверялись.

### F-11 (Medium) — Обработка недоверенных медиа нативными парсерами и отсутствие квот/очистки Garage

- **Расположение:** `backend/src/main/java/com/cards/modules/media/ImageStorage.java:38-40,55-110`; `backend/src/main/java/com/cards/modules/media/MarketVideoStorage.java:34-35,47-59,68-74`; `backend/src/main/resources/application.properties:29-30`; `docs/architecture/06-api-and-security.md:418-423,468`.
- **Доказательство:** изображения: лимит 10 МиБ (`ImageStorage.java:38,55`), ≤20 000 000 пикселей (39,88), формат определяется по содержимому через `ImageIO` (78-88), перекодирование в PNG и `cwebp -q 82` с таймаутом 30 с (95-106), семафор на 2 одновременные операции (40,68), временные файлы удаляются в `finally` (108-110). Видео: лимит 50 МиБ (34,47), проверка сигнатуры `ftyp` (по docs 419), `ffprobe -protocol_whitelist file,pipe` (70), обязательный поток H.264 (74), длительность 1..300 с (77), таймаут 15 с, семафор на 2 (35), временный файл удаляется в `finally` (58-59). Multipart-лимиты `50MB`/`51MB` (`application.properties:29-30`). Документация признаёт: файлы не удаляются из Garage при удалении сущностей, квот на объём/число файлов нет (`docs/architecture/06:423,468`). `ffprobe` и `cwebp` вызываются для недоверенного пользовательского файла; версии пакетов (`ffmpeg`, `libwebp-tools`) в образе не зафиксированы и обновляются через `apk add` при сборке (`Dockerfile:15`).
- **Предусловия:** аутентифицированный пользователь (или владелец мероприятия/игры, в зависимости от эндпоинта) загружает изображение/видео; для накопления файлов — многократная загрузка без удаления.
- **Влияние:** уязвимость/краш в `ImageIO`/`cwebp`/`ffprobe` может привести к выполнению кода или отказу обработчика (усугубляется запуском контейнера от root, см. F-16); тяжёлые файлы создают CPU/память-нагрузку, хотя семафор и таймауты ограничивают конкурентность; отсутствие квот/очистки позволяет бесконечно занимать диск Garage и накапливать неиспользуемые объекты, что со временем может привести к отказу хранилища. Политика `-protocol_whitelist file,pipe` снижает риск SSRF через ffprobe, но не заменяет обновление ffmpeg.
- **Рекомендация:** закрепить версии/регулярно обновлять `ffmpeg`/`libwebp` и образы; запускать энкодеры под непривилегированным пользователем с минимальными capabilities/лимитами ресурсов; добавить квоты на пользователя/мероприятие и фоновую очистку Garage (включая осиротевшие объекты), мониторинг заполнения; ограничить частоту загрузок; рассмотреть антивирусную проверку и/или перекодирование в изолированном процессе; сохранить существующие лимиты и добавить тесты на граничные/повреждённые файлы.
- **Тесты:** `ImageStorageTest`/`MarketVideoStorageTest` (границы, типы, таймауты), интеграционные тесты с реальными `ffprobe`/`cwebp` (сейчас успешный путь без Garage не проверяется, `docs/architecture/08-testing.md:396`); тест очистки временных файлов и квот; фаззинг повреждённых изображений/видео.
- **Уверенность:** высокая по лимитам и отсутствию квот (последнее подтверждено docs); эксплуатационная вероятность парсерных уязвимостей не проверялась.

### F-12 (Medium) — Не enforced лимит 1000 карточек и отсутствие валидации размеров `ContentBlock`

- **Расположение:** `backend/src/main/java/com/cards/modules/content/card/CardSide.java:11-16`; `backend/src/main/java/com/cards/modules/content/card/ContentBlock.java:11-19`; `backend/src/main/java/com/cards/modules/content/card/Card.java:25-52`; `backend/src/main/java/com/cards/modules/content/card/CardService.java`; `backend/src/main/java/com/cards/modules/content/card/CardRepository.java`; `docs/HANDBOOK.md:1120-1125`.
- **Доказательство:** `CardSide.blocks` — это `List<ContentBlock>` без ограничений, `ContentBlock` содержит `String type`, `String content`, `String fileId`, `String url`, `Object data` без `@Size`/`@Pattern` и без whitelist типов (`ContentBlock.java:13-19`). В `CardService.create` лимит карточек не проверяется, хотя `countByDeckId` есть в репозитории (`docs/HANDBOOK.md:1120-1122` подтверждает: лимит F.2.2 только в плане, `countByDeckId` не вызывается). Для JSON-тел явный лимит размера в проверенной конфигурации не найден (multipart-лимиты `application.properties:29-30` относятся к multipart-запросам; фактический лимит HTTP-тела/Jackson не проверялся). Санитизация `v-html` на фронтенде есть (`renderDoc.ts:14-19`; `markdown.ts:10-13`), поэтому утверждение HANDBOOK о «прямом пути к XSS через v-html» в текущем коде не подтверждается — риск снижен, но зависит от корректности `DOMPurify` и рендера.
- **Предусловия:** аутентифицированный пользователь создаёт/редактирует карточки и колоды; отсутствие лимита на размер JSON-запроса/документа.
- **Влияние:** можно создать колоду с неограниченным числом карточек и огромными текстами/JSON-блоками, что увеличивает MongoDB-документы, память backend, трафик и время рендера/передачи; возможно исчерпание памяти/диска и отказ для других пользователей. Произвольные `type`/`data` усложняют рендер и могут приводить к ошибкам UI/непредвиденному поведению. Прямая XSS-эксплуатация через `v-html` требует обхода `DOMPurify` или иного вектора — не подтверждена.
- **Рекомендация:** проверять `countByDeckId` перед созданием карточки с настраиваемым лимитом; валидировать `ContentBlock` (белый список `type`, ограничения на длину `content`/`url`/`fileId`, размер/схему `data`, количество блоков на сторону); ввести ограничение размера JSON-тела на уровне Spring/Tomcat/Jackson; добавить пагинацию с верхним пределом; серверная санитизация/нормализация rich-text; обновить docs/HANDBOOK (риск XSS снижен санитайзом, но валидация нужна).
- **Тесты:** превышение лимита карточек → `4xx`; блок с неизвестным типом/огромным текстом/`data` → `400`; слишком большой JSON → `4xx`; тест рендера экранированного/санитизированного HTML; нагрузочный тест на максимальный документ.
- **Уверенность:** высокая по отсутствию проверок; фактический максимальный размер JSON-тела и влияние на память не тестировались.

### F-13 (Low) — Публичные колоды доступны по `deckId` без rate limiting; внутренние поля не скрываются

- **Расположение:** `backend/src/main/java/com/cards/modules/content/access/AccessService.java:22-27`; `docs/architecture/06-api-and-security.md:470`; `backend/src/main/java/com/cards/modules/content/deck/Deck.java`; `backend/src/main/java/com/cards/modules/content/card/Card.java`.
- **Доказательство:** `AccessService.getDeckForRead` возвращает колоду, если она публичная, без ограничения частоты и без проверки владельца (`AccessService.java:22-27`). Чтение публичных колод доступно любому аутентифицированному аккаунту; отдельного лимита на перебор `deckId` нет. Документация фиксирует, что `Deck`/`Card` отдаются как есть и внутренние поля вроде `ownerId` не скрываются (`docs/architecture/06:470`).
- **Предусловия:** аутентифицированный аккаунт; известен или перебирается `deckId` (MongoDB ObjectId имеет высокую энтропию, но идентификаторы возвращаются в API/URL и могут утекать).
- **Влияние:** массовое скачивание публичных колод/контента и раскрытие `ownerId`/служебных полей; для злоумышленника с аккаунтом это облегчает картирование и сбор контента. Публичность колод — намеренная функция, поэтому это не обход авторизации, а вопрос минимизации данных и ограничения перебора.
- **Рекомендация:** отдавать публичные и приватные колоды через явные DTO без `ownerId` и внутренних полей; добавить rate limiting/квоты на чтение и перечисление; не возвращать внутренние идентификаторы в сообщениях об ошибках (F-10); пересмотреть необходимость доверять `deckId` без дополнительных проверок.
- **Тесты:** проверить, что ответы не содержат `ownerId`/служебных полей; `403/404` для приватных колод другого владельца; лимит частоты на чтение; регрессия публичного доступа.
- **Уверенность:** средняя (код доступа подтверждён; состав DTO проверялся по совокупности docs/кода, а не полным аудитом всех сериализаций).

### F-14 (Low) — Отладочный уровень логирования `com.cards=DEBUG` в общей конфигурации

- **Расположение:** `backend/src/main/resources/application.properties:41-48`; `docs/architecture/06-api-and-security.md:455`.
- **Доказательство:** в `application.properties:42` для `com.cards` установлен уровень `DEBUG` (значение ключа не является секретом, но в отчёте не воспроизводится дословно вместе с остальными настройками). Документация утверждает, что логируются только идентификаторы/технические события, а токены/пароли/заголовки не пишутся (`docs/architecture/06:455`). Аудит кода не выявил логирования токенов/паролей, но полный анализ всех DEBUG-сообщений фреймворков и будущих изменений не выполнялся; фактические логи не смотрелись.
- **Предусловия:** production-запуск с этой конфигурацией; DEBUG-логи пишутся в файл/консоль (параметры `logging.file.name` и rolling policy — `application.properties:46-48`).
- **Влияние:** рост объёма логов и дискового пространства, операционный шум, повышенный риск случайного попадания чувствительных данных в логи при добавлении отладочных сообщений или включении DEBUG для Spring Security/HTTP-клиентов. Прямой утечки в текущем коде не подтверждено.
- **Рекомендация:** использовать `INFO`/`WARN` для `com.cards` в production-профиле; проверить, что не включены DEBUG для Spring Security, HTTP-клиентов и транзакций; добавить маскирование/фильтр для заголовков `Authorization`, `X-Player-Token`, `X-Join-Request-Secret`, cookie; настроить ротацию и мониторинг; добавить тест/проверку логов на отсутствие секретов.
- **Тесты:** интеграционный тест, перехватывающий лог при логине/регистрации/лобби и проверяющий отсутствие пароля, refresh-токена, access-токена, `Authorization`, `X-Player-Token`, `X-Join-Request-Secret`; проверка профиля логирования.
- **Уверенность:** высокая по конфигурации; риск утечки — низкий/не подтверждён.

### F-15 (Low) — Секреты и цепочка поставки в CI: пример с предзаполненными секретами, отсутствие secret-scanning и проверки host key

- **Расположение:** `credentials.env.example`; `.gitignore:1-2`; `.github/workflows/backend.yml:21-33,35,61-68,86-129`; `.github/workflows/frontend.yml:50-58,61-79`; `docker-compose.yml:99-100`.
- **Доказательство:** `credentials.env.example` содержит предзаполненные примерные значения `POSTGRES_PASSWORD` и `JWT_SECRET` (значения в отчёте не приводятся). `.gitignore` исключает `credentials.env` (строка 2). Backend-workflow формирует `credentials.env` из GitHub Secrets (`backend.yml:24-68`), проверяет непустоту/однострочность и длину `JWT_SECRET` (Base64 ≥32 байт) и пишет файл с `umask 077` (35, 62-66), но затем упаковывает его в `backend-release.tar.gz` (`backend.yml:91-94`) и передаёт по SCP/SSH (`97-105`); на сервере файл ставится с правами `600` (`125`). В workflow не выполняется secret-scanning (`git secrets`/gitleaks/детекторы), а экшены закреплены тегами (`actions/checkout@v4`, `actions/setup-java@v4`, `appleboy/ssh-action@v1.2.5`, `appleboy/scp-action@v1.0.0`), а не commit SHA. Frontend-workflow проверяет `SSH_HOST_FINGERPRINT` (52-57), в backend-workflow проверка fingerprint в проверенных строках отсутствует.
- **Предусловия:** копирование примера конфигурации в production без замены секретов; компрометация CI/раннера/действия; MITM при отсутствии проверки host key; случайное попадание `credentials.env` в артефакт/лог/репозиторий.
- **Влияние:** слабые/известные значения БД или JWT-секрета при копировании примера приведут к компрометации БД/подделке токенов; секреты проходят через раннер и SSH-канал; уязвимость или компрометация действия с тегом может дать доступ к секретам production-окружения; без host-key fingerprint повышается риск MITM при деплое (особенно если action не использует known_hosts). Значения секретов в `credentials.env` не открывались, их стойкость не проверялась.
- **Рекомендация:** убрать предзаполненные значения из `credentials.env.example` (оставить пустые плейсхолдеры и инструкцию генерации); включить secret-scanning (gitleaks/trufflehog) и проверку diff в CI; закрепить actions по commit SHA, минимизировать `permissions`, не использовать `pull_request_target` с секретами; добавить проверку host key fingerprint в backend-workflow (как во frontend), `persist-credentials: false`; по возможности избегать передачи секретов в архиве (использовать GitHub Environments с защитой, OIDC/секрет-менеджер, доставку только на сервер); убедиться, что `backend-release.tar.gz` не остаётся на раннере/сервере (trap уже чистит на сервере, `backend.yml:121`); ротация секретов и аудит доступа.
- **Тесты:** `grep`/secret-scanner в CI; тест пайплайна на отсутствие секретов в логах; проверка, что `credentials.env.example` не содержит валидных секретов; smoke-проверка подключения с fingerprint.
- **Уверенность:** высокая по конфигурации; фактические значения production-секретов и логов не проверялись.

### F-16 (Low) — Контейнер backend запускается от root и не имеет healthcheck

- **Расположение:** `Dockerfile:12-21`; `docker-compose.yml:76-110`; `docs/architecture/06-api-and-security.md:413`.
- **Доказательство:** в `Dockerfile` нет инструкции `USER`; runtime-стадия основана на `eclipse-temurin:25-alpine`, устанавливает `libwebp-tools` и `ffmpeg`, копирует `app.jar` и запускает `java -jar app.jar` от пользователя по умолчанию (root). В `docker-compose.yml` для `spring-app` не найдено `user:`, `read_only`, `cap_drop`, `security_opt` или `healthcheck` (healthcheck есть у других сервисов: `docker-compose.yml:28,52,70`). При этом порты сервисов опубликованы только на `127.0.0.1` (`docker-compose.yml:8,20,39,65,82`), что снижает внешнюю поверхность.
- **Предусловия:** эксплуатация контейнера с образом из репозитория; успешная эксплуатация уязвимости в приложении или медиа-парсере (F-11).
- **Влияние:** выполнение кода в контейнере от root упрощает побег/повреждение смонтированных данных и повышает последствия RCE; отсутствие healthcheck усложняет автоматическое обнаружение зависания/деградации и оркестрацию перезапуска. Ограничение портов на loopback частично компенсирует сетевой риск.
- **Рекомендация:** создать непривилегированного пользователя и переключиться на него (`USER`), сделать корневую ФС read-only с tmpfs для временных файлов и рабочего каталога, сбросить capabilities/включить `no-new-privileges`, задать лимиты CPU/памяти, добавить healthcheck (например, лёгкий HTTP-эндпоинт или проверку порта; не публиковать подробности наружу), закрепить базовый образ по digest и минимизировать runtime-пакеты.
- **Тесты:** `docker inspect`/CI-проверка `User` и `Healthcheck`; smoke-тест healthcheck; тест записи временных файлов в `/tmp` при read-only root; проверка, что приложение не требует root.
- **Уверенность:** высокая по конфигурации.

### F-17 (Info) — Демо-аккаунт и `DEMO_ENABLED`

- **Расположение:** `backend/src/main/java/com/cards/modules/demo/DemoData.java:43,51,54-56`; `backend/src/main/resources/application.properties:27-28`; `docker-compose.yml`.
- **Доказательство:** `DemoData` создаёт демо-аккаунт с email `demo@example.invalid` и при включённом демо-режиме требует `DEMO_PASSWORD` длиной 8–72 символа (`DemoData.java:43,54-56`). В `docker-compose.yml` переменная `DEMO_*` не задана; фактическое значение `app.demo.enabled` в production не проверялось (значения в отчёте не раскрываются).
- **Предусловия:** `DEMO_ENABLED=true` в production и/или известный/слабый `DEMO_PASSWORD`.
- **Влияние:** если демо-режим включён в production, появляется дополнительный аккаунт с известным email и, возможно, слабым паролем/демо-контентом; это увеличивает поверхность входа и может использоваться как точка входа. Если режим выключен, риск отсутствует.
- **Рекомендация:** подтвердить `DEMO_ENABLED=false` в production; если демо нужно, задать случайный пароль, ограничить доступ/срок жизни и не связывать демо-аккаунт с реальными данными; добавить проверку конфигурации на старте, запрещающую демо-режим с production-профилем.
- **Тесты:** тест конфигурации production-профиля (демо выключено); тест `DemoData` на длину пароля и отсутствие привязки к существующему email.
- **Уверенность:** высокая по коду; фактическая production-настройка не проверена.

### F-18 (Info) — CI не запускает тесты; отсутствие E2E и проверок безопасности

- **Расположение:** `.github/workflows/backend.yml:86`; `.github/workflows/frontend.yml:35-48,110-123`; `docs/architecture/08-testing.md:387-400`.
- **Доказательство:** backend-workflow собирает `./gradlew clean build -x test` (тесты исключены); frontend-workflow выполняет `npm ci`, `npm run lint`, `npm run generate` и дымовые `curl`-проверки статики (`frontend.yml:110-123`), но не `npm test`, не `nuxt typecheck`, не E2E. `docs/architecture/08-testing.md:387-400` подтверждает: CI не запускает тесты; без Docker интеграционные тесты молча пропускаются; E2E/браузерных тестов нет; `nuxt typecheck` красный; часть HTTP-тестов отсутствует.
- **Предусловия:** внесение изменений в безопасность/контроллеры/фронтенд без локального запуска полного набора тестов.
- **Влияние:** регрессии в авторизации, CORS, cookie, заголовках, rate limiting и санитизации могут попасть в production незамеченными; зелёный CI не означает прохождения тестов безопасности.
- **Рекомендация:** запускать backend-тесты (включая Testcontainers/PostgreSQL/Mongo в отдельном job), frontend unit/typecheck/E2E (Playwright) на PR; добавить security-тесты (CORS, headers, rate limit, JWT claims, enumeration, cookie attributes), SAST/secret-scanning и dependency-check; сохранять отчёты покрытия; не допускать «тихих» skip без Docker — падать или явно помечать job.
- **Тесты:** чек-лист CI: `./gradlew test`, `npm run typecheck`, unit/E2E, контрактные тесты API, smoke-проверки заголовков/CORS.
- **Уверенность:** высокая по workflow и docs.

---

## 4. Расхождения документации и кода

| Область | Документ/утверждение | Фактически в коде | Рекомендация |
|---|---|---|---|
| Уникальность `username` | `docs/HANDBOOK.md:1136-1139`: «`username` не уникален»; `docs/architecture/06-api-and-security.md:464`: «`username` не уникален» | `V2__unique_username.sql` добавляет `users_username_key UNIQUE(username)`; `AuthService.java:37-46` проверяет username и возвращает отдельный `409`; `Users.java:24-25` при этом не имеет `unique = true` в JPA | Исправить docs (уникальность есть в БД), добавить `unique = true` для согласованности ORM и описать смену username (F-07) |
| Ответы регистрации | `docs/architecture/06:361` упоминает только дубль email; `docs/architecture/06:175` описывает только `email`-дубль | `AuthService.java:26-27,43-46` возвращает разные `409` для email и username | Обновить контракт API и тесты; см. F-02 |
| Вход по email/username | `docs/architecture/06:70,106,175-176`: логин принимает только email (в схеме `{email, password}`) | `LoginRequest.java:6-10` принимает поле `username` с `@JsonAlias("email")`; `CustomUserDetailsService.java:21-25` ищет по email, затем по username | Либо задокументировать вход по email или username, либо убрать `@JsonAlias` и поиск по username; решить вопрос коллизии (F-07) |
| Комментарий об удалении аккаунта | `UserService.java:81-84` (устаревший комментарий): «Токены устройств не отзываются: хранилище токенов ещё не реализовано» | Хранилище refresh-токенов реализовано (`RefreshTokenService.java`), при удалении пользователя refresh-токены удаляются каскадом FK (`V1__baseline.sql:2378-2387`), access-JWT остаётся до `exp` (F-03) | Обновить комментарий; явно описать отзыв refresh каскадом и остаточный риск access |
| Указание `JwtDecoder` | `docs/architecture/06:395`: проверяются подпись и срок | Проверяются подпись/срок, но не проверяются `iss`/`aud` (`JwtConfig.java:40-42`) | Дополнить документацию и закрыть F-04 |
| Атрибуты cookie | `docs/HANDBOOK.md:1110-1113`: «если `sameSite` не задан…»; `docs/architecture/06:466` корректно фиксирует отсутствие `httpOnly` | `nuxt.config.ts:58-74`: `sameSite: 'lax'`, `maxAge`, имена cookie; `httpOnly` не задан; `secure` — на HTTPS (`00.auth-config.ts:13-20`) | Уточнить HANDBOOK: `SameSite=Lax` задан, `HttpOnly` отсутствует; проверить фактические `Set-Cookie` на staging/production (F-05) |
| Риск XSS в `v-html` | `docs/HANDBOOK.md:1123-1126`: контент рендерится как есть, «прямой путь к XSS через `v-html`» | `renderDoc.ts:14-19` и `markdown.ts:10-13` санитизируют через `DOMPurify.sanitize`; `BlocksView.vue:39-53` использует эти функции; `AppIcon.vue:100` — статическая карта; валидация `ContentBlock` при этом отсутствует (F-12) | Обновить оценку риска: санитизация есть; добавить серверную валидацию/whitelist типов |
| Уровень логирования | `docs/architecture/06:455`: логируются только идентификаторы/технические события | В `application.properties:42` для `com.cards` установлен `DEBUG`; фактический вывод логов не проверялся | Перевести production на `INFO`/`WARN`, проверить логи (F-14) |
| Production-заголовки | `docs/architecture/06:412-413,469`: заголовки зависят от Caddy/сервера и требуют проверки | `deploy/67-cards.caddy` не задаёт security-заголовки; `nuxt-security` — dev/Node | Не противоречие, а открытый пункт: настроить и проверить заголовки в Caddy (F-06) |
| Тесты и CI | `docs/architecture/08-testing.md:387-400`: CI не запускает тесты, часть HTTP-тестов отсутствует | `.github/workflows/backend.yml:86` — `-x test`; `.github/workflows/frontend.yml:35-48` — lint/generate | Документация соответствует коду; закрыть пробелы (F-18) |

Других противоречий, влияющих на безопасность, при чтении ключевых docs и кода не выявлено. Утверждения `docs/architecture/06:427-428` (лимитер, отсутствие rate limiting auth), `docs/architecture/06:432-451` (сокрытие ответов), `docs/architecture/06:462-470` (остаточные риски) в целом соответствуют проверенному коду, за исключением перечисленных строк.

---

## 5. Гипотезы, предположения и открытые вопросы

Ниже перечислены утверждения, которые **не подтверждены** статической проверкой и требуют проверки на staging/production. Они не являются установленными уязвимостями.

| ID | Вопрос / гипотеза | Почему важно | Как проверить |
|---|---|---|---|
| H-01 | Production-трафик проходит через reverse proxy (Caddy/Tuna), и `HttpServletRequest.getRemoteAddr()` возвращает адрес прокси | Если так, `LobbyJoinLimiter` считает общий лимит 60/мин на всех клиентов (F-09): ложные `429` и возможность исчерпать лимит одним клиентом; при этом `X-Forwarded-For` не обрабатывается | Проверить схему сети/логи Caddy и фактический `remoteAddr` в безопасном тесте на staging; проверить effective `server.forward-headers-strategy` |
| H-02 | Внешний Caddy/прокси может добавлять security-заголовки вне `deploy/67-cards.caddy` | Если нет — production работает без CSP/HSTS/frame-ancestors/nosniff (F-06) | `curl -sI` на `/67-cards/`, HTML, `_nuxt/*` и API; проверить заголовки в браузере |
| H-03 | Фактические `Set-Cookie` для `67cards.token`/`67cards.refresh` могут отличаться от конфигурации (например, NuxtAuth добавляет `HttpOnly`) | От этого зависит риск кражи токенов при XSS (F-05) | На staging посмотреть ответ `/api/auth/login` и `/api/auth/refresh` (атрибуты `HttpOnly`, `Secure`, `SameSite`, `Path`, `Domain`, `Max-Age`) |
| H-04 | Значение `CORS_ALLOWED_ORIGINS` в production может содержать лишние origins или отличаться от репозитория | Ошибка origin-политики делает браузерную границу слишком широкой (F-08) | Проверить GitHub Environment variables/фактический `credentials.env` без вывода секретов; выполнить preflight-проверки с разрешённым и запрещённым Origin на staging |
| H-05 | `DEMO_ENABLED` в production может быть включён | Появляется демо-аккаунт с известным email и паролем из env (F-17) | Проверить effective-конфигурацию production (без печати значений секретов) |
| H-06 | `JWT_SECRET` в production может переиспользоваться другим сервисом или не ротироваться | Отсутствие `iss`/`aud` (F-04) и общий HS256-ключ повышают риск подмены/приёма чужого токена | Аудит секретов и владельцев сервисов; проверить длину/уникальность без вывода значения; план ротации |
| H-07 | Заголовки и CSP реальной production-сборки могут отличаться от локального `.output/public` | Локальный артефакт неполный/устаревший (нет `index.html` и `200.html`), выводы по нему недостоверны | Собрать `npm run generate` в чистом окружении и проверить раздачу через Caddy на staging; сравнить с CI-проверками `frontend.yml:96-98` |
| H-08 | Версии `ffmpeg`, `libwebp-tools`, ImageIO/JDK и npm-зависимостей могут содержать известные уязвимости | Нативные парсеры обрабатывают недоверенные файлы (F-11), а npm-цепочка поставляется в браузер | Запустить dependency-check/SCA и проверить версии пакетов в образе; настроить регулярные обновления |
| H-09 | Коллация PostgreSQL для `email`/`username` может быть регистронезависимой (CITEXT) или иной | От этого зависит фактическое наличие case-дублей email (F-07) | Посмотреть DDL `users` в production/staging и проверить вход/регистрацию с разным регистром на тестовом окружении |
| H-10 | DEBUG-логи `com.cards` могут содержать больше данных, чем предполагает docs | Возможна утечка идентификаторов/деталей в логи (F-14) | Просмотреть реальные логи (с маскированием секретов) и проверить конфигурацию logging в production-профиле |
| H-11 | Дополнительные свойства могут задаваться через `SPRING_APPLICATION_JSON`/переменные окружения и переопределять `application.properties` | Например, уровень логирования, лимиты multipart, CORS, demo-режим | Проверить effective-конфигурацию Spring (actuator/env недоступен — по env-файлу/README деплоя, без печати секретов) |
| H-12 | Незакоммиченные изменения другого исполнителя (`GameVersionWriter.java`, `GameDraftReader.java`) могут влиять на игровую логику | Их корректность и безопасность в этот аудит не входили | Отдельное ревью и тесты после завершения работы другого исполнителя |
| H-13 | Удаление аккаунта не атомарно между PostgreSQL и MongoDB; возможны осиротевшие данные | `UserService.deleteAccount` сначала удаляет контент через `deckService`, затем пользователя; сбой между шагами оставляет расхождения | Проверить сценарии сбоя/повторного удаления; добавить фоновую сверку (это также отмечено в `docs/HANDBOOK.md:1130-1132`) |

---

## 6. Матрица доступа

Основано на `SecurityConfig.java:23-44` и проверках в сервисах/контроллерах. Примечание: Spring Security проверяет JWT/`permitAll`, а прикладные проверки (владение, токен игрока, фаза раунда) выполняются в сервисах/репозиториях.

| Группа маршрутов | HTTP-методы | Правило Spring Security | Прикладная проверка / примечание |
|---|---|---|---|
| `/api/auth/register`, `/login`, `/refresh`, `/logout` | POST | `permitAll` (`SecurityConfig.java:28`) | Валидация DTO, проверка пароля/refresh; rate limiting отсутствует (F-01); enumeration на регистрации (F-02); logout отзывает refresh-семью |
| `/api/users/me` и профиль | GET/PATCH/DELETE | `authenticated` (`anyRequest`, строка 39) | `CurrentUserService` по claim `uid`; смена email/пароля требует `currentPassword`; access-JWT не отзывается до `exp` (F-03); смена username/email (F-07) |
| `POST /api/lobby/join` | POST | `permitAll` (`SecurityConfig.java:29`) | DTO, `X-Join-Request-Id` (UUIDv4), `X-Join-Request-Secret`, `LobbyJoinLimiter`; короткий код/приглашение; гость без аккаунта получает токен игрока |
| `POST /api/sessions/join` | POST | `authenticated` (не входит в явные `permitAll`; см. `SecurityConfig.java:28-39`) | Требуется JWT аккаунта; `LobbyJoinLimiter`; проверка `X-Join-Request-*`; привязка к `userId`; лимит 30 игроков и защита повторного входа (`LobbyService.java:181-222`) |
| `POST /api/lobby/{id}/leave` | POST | `permitAll` (`SecurityConfig.java:30`) | Проверка `X-Player-Token` и хэша токена; `kicked_at IS NULL` (`LobbyService.java:243-250`) |
| `GET /api/lobby/{id}` | GET | `permitAll` (`SecurityConfig.java:31`) | Проверка токена игрока; после `CLOSED` список игроков не отдаётся (`LobbyService.java:229-241`) |
| `GET /api/lobby/{id}/game`, `/game/jeopardy` | GET | `permitAll` (`SecurityConfig.java:32-33`) | `X-Player-Token`/ведущийский JWT; проекция по фазе/роли (`PlayController`, `PlayViewReader`, `JeopardyViewReader`) |
| `GET /api/lobby/{id}/game/{auction,roulette,case}` | GET | `permitAll` (`SecurityConfig.java:34`) | Проверка токена/владения; сокрытие чужих ставок/результатов до `RESULT` |
| `POST .../auction/bid`, `.../roulette/bet`, `.../jeopardy/{ready,answer,select}`, `.../game/{answer,bet}` | POST | `permitAll` (`SecurityConfig.java:35-38`) | Токен игрока/хост-сессия, состояние раунда, дедлайны, идемпотентность/блокировки; rate limiting на игровые действия не выделен |
| `GET /api/lobby/{id}/game/images/{imageId}` | GET | `permitAll` (`SecurityConfig.java:37`) | Только текущее изображение раунда/фазы для участника; иначе `404` (`GameImageController`, `PlayService.currentImage`) |
| Раздел колод/карточек (кроме публичного чтения) | GET/POST/PATCH/DELETE | `authenticated` | Владелец колоды; публичная колода доступна любому аутентифицированному (`AccessService.java:22-27`; F-13) |
| Мероприятия, хостовые сессии, корректировки, управление игрой | GET/POST/PATCH/DELETE | `authenticated` | Проверка `owner_id` ведущего/владельца мероприятия (`PlayRepository`, `LobbyService`, `GameService`); попытки чужого доступа → `404/403` |
| Загрузка/чтение изображений мероприятий, рынка и видео | GET/POST | `authenticated` | Изображения — через `AccessService`/владельца; видео рынка — только владелец и только в разрешённой фазе (`MarketVideoController`); `Cache-Control: no-store`, `nosniff` |
| Роли | — | Ролей в правилах доступа не найдено | `SecurityConfig` не использует `hasRole`/`hasAuthority`; `Role.ADMIN` не даёт дополнительных прав (`docs/architecture/06:397`); claim `role` лишь формирует authority |

**Сетевая граница:** наружу опубликованы только Caddy/Tuna (TLS на прокси); PostgreSQL, MongoDB, Redis, Garage и backend в `docker-compose.yml` слушают `127.0.0.1` (`docker-compose.yml:8,20,39,65,82`). Фактическая конфигурация production-прокси не проверялась (H-01/H-02). **CSRF:** отключён на backend и frontend; API не использует автоматическую cookie-аутентификацию, но токены хранятся в доступных JS cookie и web storage (F-05).

---

## 7. Покрытие тестами и пробелы

> **Важно:** тесты в рамках этого аудита **не запускались**. Выводы о покрытии сделаны по чтению исходников тестов и `docs/architecture/08-testing.md`; зелёный статус тестов не подтверждён.

### 7.1. Что покрыто существующими тестами (по исходникам)

| Область | Тесты | Что подтверждают |
|---|---|---|
| Refresh-токены | `RefreshTokenPostgresTest` | Ротация, хранение хэшей, обнаружение повторного использования, отзыв семьи, logout, `revokeAllForUser`, каскадное поведение |
| Регистрация | `RegistrationHttpTest`, `RegistrationPostgresTest` | `409` для занятого email/username, валидация DTO, гонка `23505`; тесты сейчас закрепляют разные сообщения (F-02) |
| Профиль | `ProfileHttpTest`, `UpdateProfileRequestTest`, `UserServiceTest` | `GET/PATCH/DELETE /api/users/me`, `no-store`, `404` после удаления, валидация размеров, очистка паролей, удаление аккаунта; смена username на занятый не покрыта |
| Вход | `AuthServiceTest`, `AuthServiceLoginTest`, `AuthenticatedApiTest` | Аутентификация, общее сообщение `401`, сценарии JWT; нет проверки `iss`/`aud` и отзыва access |
| Гостевой доступ и игры | `JeopardyGuestSecurityTest`, `LobbyModesPostgresTest`, `LobbyPostgresTest`, `LobbyScoresPostgresTest`, `GameImageControllerTest`, `AuctionRulesTest`, `EconomyRulesTest`, `CaseRulesTest`, `JeopardyOralQuestionTest` | Доступ к гостевым/аккаунт-маршрутам, токены игроков, идемпотентность входа, сокрытие ответов/ставок, картинки раунда, игровые инварианты |
| Медиа | `ImageStorageTest`, `MarketVideoStorageTest`, `GarageIntegrationTest` (условный) | Лимиты/валидация изображений и видео; успешный путь `ffprobe`/`cwebp` с Garage без условия `CARDS_TEST_GARAGE=true` не проверяется |
| Колоды/карточки | `AccessServiceTest`, `DeckHttpTest`, `CardHttpTest`, `CardServiceTest`, `DeckServiceTest` | Базовые права чтения/записи, приватность, CRUD; нет лимита 1000 карточек и размеров `ContentBlock` |
| Кэши/демо | `PublishedQuestionCacheTest`, `RecentDecksCacheTest`, `DemoDataTest`, `DemoIntegrationTest` (условный) | Логика кэшей и демо-данных |
| Frontend | 9 файлов/33 теста по `docs/architecture/08-testing.md:391` | Утилиты, `useCardDraft`, часть логики; Vue-компоненты, `useApi`, плагины, E2E и безопасность не покрыты |

### 7.2. Пробелы по находкам

| Находка | Пробел в тестах |
|---|---|
| F-01 | Нет тестов rate limiting/блокировки для `/api/auth/login`, `/register`, `/refresh`, `/logout` (`docs/architecture/08-testing.md:394`) |
| F-02 | Нет теста на одинаковость ответов/тайминга для занятого email и username; существующие тесты проверяют разные сообщения |
| F-03 | Нет HTTP-тестов отзыва access-JWT после logout/смены пароля/удаления; `RefreshTokenPostgresTest` проверяет только refresh |
| F-04 | Нет тестов JWT с неверными `iss`/`aud`, HS256-подменой/ротацией ключа |
| F-05 | Нет тестов атрибутов `Set-Cookie`, очистки storage, CSP и DOM/XSS-поведения; нет E2E/браузерных тестов (`08-testing.md:390`) |
| F-06 | Нет тестов security-заголовков/дымовых проверок кроме сравнения `index.html`/`200.html`/JS-бандла (`frontend.yml:110-123`) |
| F-07 | Нет тестов `PATCH /api/users/me` с занятым username, гонок смены email/username, разного регистра и коллизии email/username |
| F-08 | Нет тестов CORS/preflight (`08-testing.md:395`) |
| F-09 | Нет тестов `LobbyJoinLimiter`/`Retry-After`, сценария прокси и нескольких экземпляров (`08-testing.md:394`) |
| F-10 | Нет негативных проверок отсутствия внутренних идентификаторов/stacktrace в телах ошибок |
| F-11 | Нет интеграционных HTTP-тестов `ImageController`/`MarketVideoController`; успешный `ffprobe`/`cwebp` без Garage не проверяется (`08-testing.md:396`) |
| F-12 | Нет тестов лимита карточек, размера `ContentBlock` и JSON-тела |
| F-13 | Нет тестов минимизации DTO/скрытия `ownerId` и rate limiting чтения |
| F-14 | Нет теста, проверяющего логи на отсутствие токенов/паролей/заголовков |
| F-15/F-16 | Нет CI-проверок secret-scanning, pinned actions, `USER`/`HEALTHCHECK` контейнера |
| F-18 | CI не запускает тесты; без Docker часть тестов молча skip; `nuxt typecheck` красный (`08-testing.md:387-392`) |

---

## 8. Приоритетный план исправлений

План учитывает ограничения проекта: Raspberry Pi 5 (4 ядра, 6 ГБ RAM), цель — 5000 платных пользователей / ~100 одновременных пользователей, текущий стек (Spring Boot, PostgreSQL, MongoDB, Redis/Redisson, Garage, Nuxt статикой за Caddy). Redis уже развёрнут, поэтому распределённые лимиты и denylist токенов не требуют новой инфраструктуры; тяжёлые проверки следует размещать вне горячего пути.

### P0 — до масштабирования и ближайшего production-релиза

1. **F-01: rate limiting/блокировка аутентификации.** Redis-лимиты по IP и идентификатору для login/register/refresh/logout; `429` + `Retry-After`; защита bcrypt от параллельной перегрузки; мониторинг и аудит без секретов.
2. **F-02: устранить enumeration.** Единый ответ для занятого email/username; выровнять тайминг; обновить `RegistrationHttpTest` и docs.
3. **F-03: отзыв access-JWT.** `jti`/`security_stamp`/`token_version`; denylist в Redis с TTL до `exp`; инвалидация при logout, смене пароля, удалении; единый `401` для удалённого аккаунта.
4. **F-07: корректная уникальность/нормализация.** Проверка `existsByUsername`, обработка `23505` как `409`, нормализация email/username, запрет коллизии email/username, `unique = true` в JPA; тесты.
5. **F-06 + F-05 (часть): заголовки и cookie.** Настроить CSP/HSTS/nosniff/frame-ancestors/Referrer-Policy в Caddy; проверить фактические `Set-Cookie`; выбрать целевую схему хранения refresh (HttpOnly+BFF или явно принятый остаточный риск) и сократить срок жизни refresh при необходимости.
6. **F-15 (часть): гигиена секретов.** Убрать предзаполненные значения из `credentials.env.example`, включить secret-scanning, закрепить actions по SHA, добавить проверку SSH host key fingerprint в backend-workflow.

**Критерии готовности P0:** тесты rate limiting, enumeration, отзыва access, занятого username/email и preflight/заголовков проходят в CI; на staging проверены `Set-Cookie` и заголовки; в production подтверждены нужные значения без раскрытия секретов.

### P1 — следующий этап

1. **F-04:** валидация `iss`/`aud`, решение по симметричному/асимметричному ключу и ротации; тесты claims.
2. **F-08:** `allowCredentials=false`, явный список заголовков/методов, строгая валидация origins, тесты CORS.
3. **F-09:** корректная обработка доверенных прокси, распределённый лимитер входа в лобби, лимиты по комнате/коду, тесты `Retry-After` и прокси-сценария.
4. **F-10:** коды ошибок и общие сообщения; убрать `getMessage()`/ID/email из ответов; негативные тесты.
5. **F-12:** лимит карточек (`countByDeckId`), валидация `ContentBlock` и размера JSON-тела, whitelist типов; тесты границ.

### P2 — укрепление и эксплуатация

1. **F-11 + F-16:** непривилегированный контейнер, read-only root/tmpfs, лимиты ресурсов, healthcheck, обновление `ffmpeg`/`libwebp`, квоты и фоновая очистка Garage, мониторинг диска; тесты обработки повреждённых файлов.
2. **F-14:** production-уровень логирования `INFO`/`WARN`, маскирование заголовков/секретов, контроль размера логов, тест проверки логов.
3. **F-13:** DTO без `ownerId`/служебных полей, rate limiting чтения/перечисления публичных колод.
4. **F-17:** подтвердить выключенность `DEMO_ENABLED` в production; защита от включения демо в production-профиле.
5. **F-18:** запуск backend-тестов (с Testcontainers), frontend unit/typecheck/E2E, security-тесты, SAST/SCA и secret-scanning в CI; убрать «тихие» skip.

### P3 — регулярно

- Ротация секретов и аудит доступов; проверка фактических заголовков/CORS/лимитов на production после каждого деплоя.
- Обновление базовых образов, `ffmpeg`, `libwebp`, npm/Maven-зависимостей; dependency-check.
- Пересмотр модели аутентификации (BFF/HttpOnly cookie, CSRF-токен при cookie-auth), аудит новых эндпоинтов на предмет rate limiting, DTO-минимизации и проверки владения.
- Контроль изменений другого исполнителя (`GameVersionWriter.java`, `GameDraftReader.java`) после их завершения.

---

## 9. Приложение

### 9.1. Состояние репозитория и границы

- Проверенная ревизия: `3f4af7a`; перед созданием отчёта `git status --short` показывал только `M backend/src/main/java/com/cards/modules/games/engine/GameVersionWriter.java` и `?? backend/src/main/java/com/cards/modules/games/engine/GameDraftReader.java`. На момент финальной проверки в рабочем дереве также присутствует `?? backend/src/main/java/com/cards/modules/demo/DemoIllustrations.java`. Все эти файлы — изменения других исполнителей; они не затрагивались и не проверялись.
- В рамках аудита создан только `SECURITY.md`. Код, тесты, конфигурация, docs и git-история не изменялись.
- Содержимое `credentials.env` не открывалось; значения реальных и примерных секретов не выводились.
- `frontend/.output/public` на момент проверки содержал `favicon.ico`, `robots.txt` и `_nuxt/`, но не содержал `index.html`/`200.html`; по нему не делалось выводов о production-сборке.
- Не выполнялись: запуск серверов/тестов/браузера, `npm run generate`, сетевые запросы, атаки, DAST, чтение production-логов и секретов.

### 9.2. Основные проверенные файлы

- **Backend:** `SecurityConfig.java`, `JwtConfig.java`, `GlobalExceptionHandler.java`, `application.properties`, `AuthController.java`, `AuthService.java`, `JwtService.java`, `CustomUserDetailsService.java`, `RefreshTokenService.java`, `ProfileController.java`, `UserService.java`, `CurrentUserService.java`, `UpdateProfileRequest.java`, `Users.java`, `LoginRequest.java`, `RegisterRequest.java`, `LobbyController.java`, `LobbyJoinLimiter.java`, `LobbyService.java`, `LobbyModels.java`, `PlayController.java`, `PlayService.java`, `PlayRepository.java`, `GameService.java`, `GameImageController.java`, `MarketVideoController.java`, `MarketVideoStorage.java`, `ImageController.java`, `ImageStorage.java`, `AccessService.java`, `Card.java`, `CardSide.java`, `ContentBlock.java`, `CardService.java`, `CardRepository.java`, `DeckService.java`, `DeckController.java`, `DemoData.java`, `BcryptSha256PasswordEncoder.java`, `V1__baseline.sql`, `V2__unique_username.sql`, `MarketMode.java`, `AuctionMode.java`, `RouletteMode.java`, `CaseMode.java`, `JeopardyMode.java`, `PlayViewReader.java`, `JeopardyViewReader.java`, `DynamicBalance.java`, `PlayDeadlineScheduler.java`, `RedisConfig.java`.
- **Frontend:** `nuxt.config.ts`, `00.auth-config.ts`, `useApi.ts`, `useAuthSession.ts`, `useAppAuth.ts`, `middleware/auth/*`, `join.vue`, `ScoreAdjustments.vue`, компоненты лобби, `useGameDrafts.ts`, `markdown.ts`, `renderDoc.ts`, `BlocksView.vue`, `AppIcon.vue`, `MediaImage.vue`, `MediaUpload.vue`, `MarketVideoUpload.vue`, маршруты `sessions/[id]` и `sessions/[id]/display`.
- **Инфраструктура/CI:** `Dockerfile`, `docker-compose.yml`, `redis.conf`, `garage.toml`, `deploy/67-cards.caddy`, `.github/workflows/backend.yml`, `.github/workflows/frontend.yml`, `.gitignore`, `credentials.env.example` (факт наличия предзаполненных полей, без значений), `frontend/.env.example`.
- **Тесты:** список файлов `backend/src/test/java` и ключевые тесты, перечисленные в разделе 7.
- **Документация:** `docs/architecture/06-api-and-security.md`, `02-backend.md`, `05-frontend.md`, `07-deployment-and-ops.md`, `08-testing.md`, `09-decisions.md`, `10-risks-and-roadmap.md`, `docs/HANDBOOK.md`, `docs/DOCKER.md`.

### 9.3. Ручной чек-лист проверки на staging/production (без раскрытия секретов)

Выполнять на staging или после согласования; значения секретов не печатать в терминал/тикеты.

1. **Заголовки статики и API:** `curl -sI https://ssnagin.ssngn.ru/67-cards/` и для JS-бандла; проверить `Content-Security-Policy`, `Strict-Transport-Security`, `X-Content-Type-Options`, `Referrer-Policy`, `frame-ancestors`/`X-Frame-Options`. Повторить для `https://backend-ssnagin.ssngn.ru/67-cards/...`.
2. **Cookie:** на staging войти тестовым аккаунтом и посмотреть `Set-Cookie` ответов login/refresh: `HttpOnly`, `Secure`, `SameSite`, `Path`, `Max-Age`; убедиться, что refresh-токен не доступен из JS (если это целевая модель).
3. **CORS:** проверить preflight `OPTIONS` с разрешённым и неразрешённым `Origin`; убедиться в отсутствии лишних origins в `CORS_ALLOWED_ORIGINS` (без печати секретов).
4. **Конфигурация:** подтвердить `DEMO_ENABLED=false` (или контролируемый демо-режим), уникальность/план ротации `JWT_SECRET`, уровень логирования, effective `server.forward-headers-strategy`, фактические `trusted proxies`.
5. **Контейнер:** проверить пользователя процесса (`id` внутри `spring-app`), наличие/работоспособность healthcheck, лимиты ресурсов, отсутствие лишних capabilities; проверить, что порты БД/Redis/Mongo/Garage не доступны извне.
6. **Логи:** проверить отсутствие `DEBUG`-шума и чувствительных данных (`Authorization`, `X-Player-Token`, `X-Join-Request-Secret`, refresh/access-токены, пароли) в логах.
7. **Медиа:** проверить версии `ffmpeg`/`cwebp` и политику обновлений; убедиться, что временные файлы удаляются и квоты/очистка Garage работают.
8. **Зависимости и CI:** запустить полный набор тестов с Docker, `nuxt typecheck`, SCA/secret-scanning; проверить, что CI не пропускает тесты молча и запускает security-проверки.

### 9.4. Заключение

Аудит не выявил Critical-находок в проверенном коде: базовые контроли (ротация refresh-токенов с reuse detection, проверка владения/фаз, сокрытие игровых ответов, санитизация rich-text, ограничения медиа, `no-store`, loopback-порты) реализованы и в значительной части покрыты тестами. Главные риски сосредоточены в **отсутствии rate limiting аутентификации (F-01)**, **раскрытии существования аккаунтов (F-02)**, **неотзываемом access-JWT (F-03)** и **хранении токенов/заголовках в production-статике (F-05/F-06)**, а также в несогласованной работе с идентификаторами профиля (F-07). Отдельного внимания требуют проверка фактической production-топологии (прокси, CORS, `DEMO_ENABLED`, заголовки, cookie) и запуск тестов/security-проверок в CI (F-18), поскольку в рамках этого статического аудита серверы и тесты не запускались.

Отчёт не является пентестом и не гарантирует отсутствие иных уязвимостей; после исправлений и изменений в коде/конфигурации рекомендуется повторное ревью с обновлением этого файла и проектных docs (раздел 4).
