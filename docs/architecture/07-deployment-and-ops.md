# 07. Деплой, окружение и эксплуатация

> Уровень логирования `com.cards` по умолчанию `INFO`; для диагностики можно
> задать `CARDS_LOG_LEVEL=DEBUG`. Файл логов по-прежнему настраивается через
> `logging.file.name` в `application.properties`.
>
> `deploy/67-cards.caddy` задаёт долгий `immutable`-кэш только хешированным
> файлам верхнего уровня `/_nuxt/` и только для успешных ответов и `304`;
> `/_nuxt/builds/*` остаётся с `no-cache`. Синтаксис проверен через
> `caddy validate`, но фактические заголовки не проверялись; перед применением
> в production требуется подтверждение владельца.

В этом разделе описано, как 67 Cards запускается локально (Windows, macOS, Linux и через туннель Tuna), какие сервисы и переменные окружения нужны, как работает деплой через GitHub Actions и как диагностировать типовые проблемы.

## 7.1. Карта окружения

```mermaid
flowchart LR
  Browser["Браузер игрока / ведущего / презентации"]
  Nuxt["Nuxt SPA\nпорт 3000"]
  Backend["Spring Boot\n127.0.0.1:16768 → 8080"]
  PG["PostgreSQL\n5432 внутри / 5433 снаружи"]
  Mongo["MongoDB 7\n27017"]
  Redis["Redis 8\n6379"]
  Garage["Garage S3\n3900"]
  Tuna["Tuna-туннель\nHTTPS → localhost:3000"]

  Browser -->|"локально http://127.0.0.1:3000/67-cards/\nили https://<tuna>/67-cards/"| Nuxt
  Browser -->|"через Tuna"| Tuna --> Nuxt
  Nuxt -->|"/api/** проксируется Nuxt"| Backend
  Backend --> PG
  Backend --> Mongo
  Backend --> Redis
  Backend --> Garage
```

Сервисы Compose и порты:

| Сервис | Контейнер | Внутри Compose | Снаружи (по умолчанию) | Назначение |
|---|---|---|---|---|
| `spring-app` | `67cards_backend` | `8080` | `127.0.0.1:16768` | REST API и раздача приватных медиа |
| `postgresql` | `postgres_container` | `5432` | `127.0.0.1:${POSTGRES_PORT:-5432}` | Транзакционное ядро |
| `mongo` | `mongo_container` | `27017` | `127.0.0.1:${MONGO_PORT:-27017}` | Коллекции и карточки |
| `redis-db` | `redis_container` | `6379` | `127.0.0.1:${REDIS_PORT:-6379}` | Кэши Redis |
| `garage` | `67-cards-garage-1` | `3900`, `3901` | `127.0.0.1:${GARAGE_PORT:-3900}` | S3-хранилище медиа |

> Имя проекта Compose — `67-cards`, поэтому имена контейнеров и томов (`67-cards_postgres_data`, `67-cards_mongo_data`, `67-cards_garage_*`) содержат этот префикс, если не задано иное.

## 7.2. Переменные окружения `credentials.env`

Файл лежит в корне репозитория, в `.gitignore` и не должен попадать в git. Его можно создать из `credentials.env.example`.

| Переменная | Обязательна | Назначение | Как получить / пример |
|---|---|---|---|
| `POSTGRES_DB` | да | Имя базы PostgreSQL | `cards_db` |
| `POSTGRES_USER` | да | Пользователь PostgreSQL | `app` |
| `POSTGRES_PASSWORD` | да | Пароль PostgreSQL | `openssl rand -hex 16` |
| `POSTGRES_PORT` | нет | Публикуемый порт PostgreSQL на хосте | `5433` (удобно, если локальный PostgreSQL занял 5432) |
| `JWT_SECRET` | да | Ключ подписи JWT, Base64 не короче 32 байт | `openssl rand -base64 32 \| tr -d '\n'` |
| `GARAGE_RPC_SECRET` | да | RPC-секрет Garage (hex 32 байта) | `openssl rand -hex 32` |
| `GARAGE_ACCESS_KEY` | да | Access key для S3-доступа backend к Garage | `openssl rand -hex 32` |
| `GARAGE_SECRET_KEY` | да | Secret key для того же доступа | `openssl rand -hex 32` |
| `GARAGE_PORT` | нет | Внешний порт S3 API Garage | `3900` |
| `CORS_ALLOWED_ORIGINS` | да для внешнего фронта | Список origin через запятую, которым разрешены запросы к API | `http://localhost:3000,http://127.0.0.1:3000,https://<tuna-домен>` |
| `MONGO_PORT`, `REDIS_PORT` | нет | Внешние порты MongoDB/Redis | `27017`, `6379` |
| `GARAGE_BUCKET` | нет | Имя бакета (по умолчанию `cards-images`) | `cards-images` |
| `DEMO_ENABLED`, `DEMO_PASSWORD` | нет | Локальный демо-аккаунт `demo@example.invalid` | по умолчанию выключен |

Пример генерации файла на macOS/Linux:

```bash
POSTGRES_PASSWORD="$(openssl rand -hex 16)"
JWT_SECRET="$(openssl rand -base64 32 | tr -d '\n')"
GARAGE_RPC_SECRET="$(openssl rand -hex 32)"
GARAGE_ACCESS_KEY="$(openssl rand -hex 32)"
GARAGE_SECRET_KEY="$(openssl rand -hex 32)"

cat > credentials.env <<EOF
POSTGRES_DB=cards_db
POSTGRES_USER=app
POSTGRES_PASSWORD=${POSTGRES_PASSWORD}
POSTGRES_PORT=5433

JWT_SECRET=${JWT_SECRET}

GARAGE_RPC_SECRET=${GARAGE_RPC_SECRET}
GARAGE_ACCESS_KEY=${GARAGE_ACCESS_KEY}
GARAGE_SECRET_KEY=${GARAGE_SECRET_KEY}

CORS_ALLOWED_ORIGINS=http://localhost:3000,http://127.0.0.1:3000,https://tmc2co-159-195-114-1.a.2na.am
EOF
chmod 600 credentials.env
```

Проверка конфигурации Compose:

```bash
docker compose --env-file credentials.env config --quiet
```

## 7.3. Локальный запуск

### Backend и инфраструктура

Требуется Docker Desktop (Windows/macOS) или Docker Engine (Linux). Из корня проекта:

```bash
docker compose --env-file credentials.env up -d --build
```

Что происходит:
- `Dockerfile` собирает `app.jar` в `eclipse-temurin:25-jdk-alpine` и запускает его в `eclipse-temurin:25-alpine` с установленными `libwebp-tools` (`cwebp`) и `ffmpeg` (`ffprobe`);
- Flyway применяет `V1__baseline.sql` к пустой базе;
- backend стартует только после `service_healthy` PostgreSQL и MongoDB; Garage стартует параллельно (`service_started`), Redis подключается лениво через Redisson.

Проверка:

```bash
docker compose --env-file credentials.env ps
docker compose --env-file credentials.env logs --tail=100 spring-app
```

Ожидаемая строка в логе: `Started App in ... seconds`.

### Frontend

Нужен Node.js 24 и npm. В отдельном терминале:

```bash
cd frontend
npm ci
npm run dev
```

Дождись строки `Local: http://127.0.0.1:3000/67-cards/`.

`nuxt.config.ts` задаёт `devServer.host: 127.0.0.1` и `port: 3000`, `app.baseURL: '/67-cards/'`. По умолчанию runtime-конфиг `apiBase: ''`, поэтому браузер ходит на `/api/...` того же origin, а Nuxt проксирует это в backend через `routeRules` (`/api/** → http://127.0.0.1:16768/api/**`).

### Первичная инициализация Garage

При чистых томах Garage нужно создать layout, бакет и ключ. Подними стек, затем:

```bash
# ID узла
docker compose --env-file credentials.env exec -T garage /garage status

# Назначить единственный узел в layout (ID из вывода выше)
docker compose --env-file credentials.env exec -T garage /garage layout assign -z dc1 -c 10G <NODE_ID>
docker compose --env-file credentials.env exec -T garage /garage layout apply --version 1

# Ключи из credentials.env
export GARAGE_ACCESS_KEY="$(grep '^GARAGE_ACCESS_KEY=' credentials.env | cut -d= -f2- | tr -d '\"')"
export GARAGE_SECRET_KEY="$(grep '^GARAGE_SECRET_KEY=' credentials.env | cut -d= -f2- | tr -d '\"')"

docker compose --env-file credentials.env exec -T garage /garage bucket create cards-images
docker compose --env-file credentials.env exec -T garage /garage key import --yes -n cards-backend "$GARAGE_ACCESS_KEY" "$GARAGE_SECRET_KEY"
docker compose --env-file credentials.env exec -T garage /garage bucket allow --read --write --owner --key cards-backend cards-images
```

Проверка: `bucket info cards-images` должен показывать строку `RWO ... cards-backend`.

Если бакет/ключ уже созданы, `bucket create` и `key import` вернут ошибку «уже существует» — это нормально; достаточно `bucket allow` и `bucket info`.

## 7.4. Запуск через Tuna (публикация локального фронтенда)

Tuna даёт один HTTPS-туннель на локальный порт. Пробрасывать нужно **только порт фронтенда 3000**: Nuxt обслуживает и страницы, и `/api/**`.

1. Подними backend Composable (`docker compose ... up -d --build`) и фронтенд (`npm run dev`).
2. В Tuna Desktop / CLI направь туннель на `127.0.0.1:3000`. Получишь адрес вида `https://<домен>.a.2na.am`.
3. Убедись, что этот origin есть в `CORS_ALLOWED_ORIGINS` в `credentials.env` (например, `https://tmc2co-159-195-114-1.a.2na.am`), и при изменении перезапусти backend:
   ```bash
   docker compose --env-file credentials.env up -d spring-app
   ```
4. Убедись, что хост разрешён в `vite.server.allowedHosts` в `frontend/nuxt.config.ts`. Сейчас там указан конкретный домен и wildcard `.2na.am`. Если домен другой — добавь его и перезапусти `npm run dev`.
5. Открывай `https://<домен>/67-cards/`.

### Почему так устроено

- `frontend/app/plugins/00.auth-config.ts` при пустом `apiBase` подставляет `window.location.origin` (абсолютный origin), иначе глобальный `$fetch` Nuxt добавил бы `app.baseURL` и запрос ушёл бы на `/67-cards/api/...`.
- `frontend/app/plugins/00.tuna-fetch.client.ts` добавляет заголовок `tuna-skip-browser-warning: 1` только к same-origin запросам `/api/...`. Tuna без этого заголовка может вернуть свою HTML-страницу подтверждения со статусом `200` вместо JSON.
- Браузерное предупреждение Tuna («Посетить») при первом открытии HTML-страницы остаётся; его нужно один раз подтвердить. API-запросы после этого работают.

## 7.5. GitHub Actions и production-деплой

В репозитории два workflow, оба запускаются на push в `main` (и вручную через Actions → Run workflow).

### Backend: `.github/workflows/backend.yml`

1. Из секретов GitHub environment `production` собирается `credentials.env`: `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`, `JWT_SECRET`, `GARAGE_RPC_SECRET`, `GARAGE_ACCESS_KEY`, `GARAGE_SECRET_KEY`; из переменной `CORS_ALLOWED_ORIGINS`.
2. Runner с JDK 25 выполняет `./gradlew clean bootJar` в `backend`. В `backend-release.tar.gz` входят `backend/build/libs/app.jar`, `deploy/Dockerfile.runtime` под именем `Dockerfile`, `.dockerignore`, `docker-compose.yml`, `redis.conf`, `garage.toml` и `credentials.env`.
3. По SSH архив копируется на сервер в `~/67-cards`. Во временном каталоге `docker compose -p 67-cards ... build spring-app` упаковывает готовый JAR без запуска Gradle. После успешной сборки workflow обновляет конфигурацию и выполняет `up -d --no-build`.
4. После старта workflow **автоматически инициализирует Garage**: ждёт готовности RPC, проверяет layout (при необходимости назначает узел в `dc1` с ёмкостью `100G` и применяет layout), создаёт бакет `cards-images`, импортирует ключ `cards-backend` из `GARAGE_ACCESS_KEY`/`GARAGE_SECRET_KEY`, выдаёт `--read --write --owner`.
5. Требуемые секреты: `HOST`, `USERNAME`, `SSH_KEY`, `PORT`, `SSH_PASSPHRASE` (если есть), `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`, `JWT_SECRET`, `GARAGE_RPC_SECRET`, `GARAGE_ACCESS_KEY`, `GARAGE_SECRET_KEY`. Переменная environment: `CORS_ALLOWED_ORIGINS`.

Перед деплоем на сервере должен быть установлен Docker с Compose. Flyway применяет миграции при старте backend; после изменения схемы нужно обновлять миграции по правилам из `docs/DOCKER.md`.

### Frontend: `.github/workflows/frontend.yml`

1. Node 24, `npm ci`, `npm run lint`.
2. `npm run generate` с `NUXT_APP_BASE_URL=/67-cards/` и `NUXT_PUBLIC_API_BASE=https://backend-ssnagin.ssngn.ru/67-cards` (production API).
3. Содержимое `frontend/.output/public` упаковывается и по SSH попадает на сервер в `~/67-cards`.
4. На сервере распаковывается в новый релиз `/var/www/67-cards/releases/release.XXXXXXXX`, атомарно переключается symlink `current`, старые релизы старше 7 дней удаляются.
5. Caddy раздаёт `/67-cards/` из `current` и делает fallback на `200.html` для SPA-роутов; статика проверяется curl-запросами после публикации.

Секреты/переменные frontend workflow: `HOST`, `USERNAME`, `SSH_KEY`, `PORT`, `SSH_PASSPHRASE`, переменная `SSH_HOST_FINGERPRINT` (обязательна, формат `SHA256:...`).

> Production-домен фронта по умолчанию — `https://ssnagin.ssngn.ru/67-cards/`, API — `https://backend-ssnagin.ssngn.ru/67-cards` (Caddy проксирует путь на backend `127.0.0.1:16768`). При изменении инфраструктуры проверь соответствие `NUXT_PUBLIC_API_BASE` и `CORS_ALLOWED_ORIGINS`.

## 7.6. Сброс и пересоздание окружения

### Только пересоздать PostgreSQL-базу

Полезно после правки baseline-миграции, когда нужно заново применить `V1__baseline.sql`:

```bash
docker compose --env-file credentials.env stop spring-app
docker exec postgres_container psql -U app -d postgres -c "DROP DATABASE IF EXISTS cards_db WITH (FORCE);"
docker exec postgres_container psql -U app -d postgres -c "CREATE DATABASE cards_db OWNER app;"
docker compose --env-file credentials.env up -d --build spring-app
```

Пользователи, мероприятия и сессии в PostgreSQL пропадут; Mongo, Garage и Redis останутся.

### Полный сброс всех данных

Удаляет PostgreSQL, MongoDB, Garage и Redis-данные (включая картинки/видео и коллекции):

```bash
docker compose --env-file credentials.env \
  -f docker-compose.yml -f docker-compose.db-tools.yml \
  down -v --remove-orphans

# Redis хранится в bind-каталоге ./redis_data, а не в named volume
docker run --rm -v "$PWD/redis_data:/data" alpine sh -c 'rm -rf /data/* /data/.[!.]* /data/..?*'

docker compose --env-file credentials.env build --no-cache
docker compose --env-file credentials.env up -d
```

После полного сброса **обязательно** заново инициализируй Garage (раздел 7.3), иначе загрузка изображений будет падать из-за отсутствия бакета/ключа.

В PowerShell удаление `redis_data` можно сделать так:

```powershell
Remove-Item -Recurse -Force .\redis_data\* -ErrorAction SilentlyContinue
```

## 7.7. Резервное копирование и тома

| Данные | Где лежат | Что теряется при `down -v` |
|---|---|---|
| PostgreSQL | named volume `67-cards_postgres_data` | пользователи, события, сессии, результаты, refresh-токены |
| MongoDB | named volume `67-cards_mongo_data` | коллекции, карточки, категории |
| Garage | named volume `67-cards_garage_data` и `67-cards_garage_meta` | изображения и видео |
| Redis | bind `./redis_data` | кэши (не источник правды) |
| Логи | stdout/stderr контейнеров, `logs/` | только для отладки |

> На текущем этапе автоматическое резервное копирование и очистка неиспользуемых файлов Garage не реализованы; учитывай это при эксплуатации.

## 7.8. Инструменты для БД (локально)

Дополнительный `docker-compose.db-tools.yml` поднимает Adminer (PostgreSQL), Compooss (MongoDB) и Zedis Web (Redis), привязанные только к `127.0.0.1`:

```bash
docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.db-tools.yml up -d adminer compooss zedis
```

Порты по умолчанию: Adminer `8081`, Compooss `8082`, Zedis `8083`. Подробности — в `README.md` и `docs/DOCKER.md`.

## 7.9. Диагностика типовых проблем

| Симптом | Причина | Решение |
|---|---|---|
| `read tcp ... connection reset by peer` от Tuna | локальный фронтенд не запущен / порт 3000 закрыт | запусти `npm run dev` в `frontend`, проверь `http://127.0.0.1:3000/67-cards/`, туннель Tuna направь на `3000` |
| `[POST] "/67-cards/api/auth/login": 400` | глобальный `$fetch` добавил `app.baseURL` `/67-cards/`, Nitro proxy не смог отрезать базу | проверь `00.auth-config.ts`: при пустом `apiBase` на клиенте должен подставляться `window.location.origin` |
| API через Tuna возвращает HTML «Требуется подтверждение» вместо JSON | Tuna без заголовка `tuna-skip-browser-warning` | проверь `00.tuna-fetch.client.ts`; он добавляет заголовок для same-origin `/api/` |
| `Blocked request. This host ... is not allowed` от Vite | домен Tuna не в `allowedHosts` | добавь домен в `vite.server.allowedHosts` в `frontend/nuxt.config.ts`, перезапусти `npm run dev` |
| CORS error из браузера | origin фронта не в `CORS_ALLOWED_ORIGINS` | добавь origin в `credentials.env`, перезапусти `docker compose --env-file credentials.env up -d spring-app` |
| `Migration checksum mismatch` после правки миграции | изменён уже применённый baseline | пересоздай PostgreSQL-базу (7.6) или `flyway repair` только в осознанном локальном сценарии; в production правь новой миграцией |
| `MongoDB ... tcmalloc mmap failed` / падение Mongo 8 на ARM64 | MongoDB 8 не подходит для Raspberry Pi 5 | используй `mongo:7` (закреплено в `docker-compose.yml`) |
| Загрузка картинок падает, в логах S3/`NoSuchBucket`/`403` | Garage не инициализирован или ключи не совпадают с `credentials.env` | заново создай layout/бакет/ключ (7.3) или проверь `bucket info cards-images` |
| Видео не проходит загрузку | нет `ffprobe` или неверный формат | убедись, что backend запущен в Docker-образе с `ffmpeg`; проверь MP4 H.264 и лимиты (до 50 МиБ / 5 минут) |
| `nuxt typecheck` падает с прежними ошибками | известные старые ошибки в `decks/[id].vue`, `apiEndpoints.ts` и др. | смотри `08-testing.md`; новые изменения не должны добавлять новые ошибки |
| Пропал пользователь/данные после сброса | был выполнен `DROP DATABASE` или `down -v` | это ожидаемо при сбросе; зарегистрируй аккаунт заново, при необходимости восстанови бэкап (если есть) |

## 7.10. Правила безопасной эксплуатации

- Не коммить `credentials.env`, не выводить значения секретов в логи команд и CI.
- В production секреты задаются в GitHub Actions environment `production`; на сервер попадает только `credentials.env` с правами `600`.
- Наружу публикуется только HTTPS reverse proxy (Caddy/Tuna), Postgres/Mongo/Redis/Garage/backend слушают `127.0.0.1`.
- При смене домена Tuna или production-фронта обновляй `CORS_ALLOWED_ORIGINS` и перезапускай backend.
- После изменения `credentials.env` с `CORS_ALLOWED_ORIGINS`/ключами пересоздавай `spring-app`, а не только перезапускай браузер.

## 7.11. Связанные разделы

- [01. Продукт и контекст](./01-product-and-context.md)
- [02. Backend](./02-backend.md)
- [03. Хранилища данных](./03-data-storage.md)
- [06. API и безопасность](./06-api-and-security.md)
- [08. Тестирование](./08-testing.md)
