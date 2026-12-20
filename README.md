# 67 Cards

Казуальная платформа для викторин и интерактивных мероприятий. Создавай наборы карточек,
собирай мероприятия из этапов и играй с друзьями в реальном времени.

[Требования](https://docs.google.com/document/d/1r_w7RIxAuTG3jx8edpk0dcFL78XL3K0w-D55ILm642U/edit?tab=t.0)

Полный разбор проекта (продукт, архитектура, данные, дизайн) — в [docs/HANDBOOK.md](docs/HANDBOOK.md).

Подробная архитектурная документация по главам — в [docs/architecture/README.md](docs/architecture/README.md).

---

## Локальная разработка

Команды ниже запускай из корня репозитория. Для запуска и проверок нужны Docker и Docker Compose. Для режима с автообновлением фронтенда дополнительно нужен Node.js 24 с npm.

### 1. Первый запуск бэкенда

Создай локальный файл настроек один раз. Если файл уже есть, команда его сохранит.

```bash
[ -f credentials.env ] || cp credentials.env.example credentials.env
openssl rand -base64 32
```

В `credentials.env` заполни `POSTGRES_USER`, `POSTGRES_PASSWORD` и `POSTGRES_DB`, а результат последней команды вставь в `JWT_SECRET`. При повторных запусках сохрани прежний ключ и параметры уже созданной БД.

```bash
docker compose --env-file credentials.env config --quiet &&
docker compose --env-file credentials.env up -d --build spring-app
```

Compose запустит бэкенд, PostgreSQL, MongoDB и Redis. Dockerfile сам соберёт JAR из исходников. API доступен на `http://127.0.0.1:16768`, внутри контейнера используется порт `8080`.

### 2. Запуск фронтенда

**Для разработки с автообновлением.** В новом терминале из корня репозитория:

```bash
cd frontend
npm ci
npm run dev
```

Открой [фронтенд на порту 3000](http://127.0.0.1:3000/67-cards/). По умолчанию он использует API на `http://127.0.0.1:16768`. Другой адрес можно задать через `NUXT_PUBLIC_API_BASE` в `frontend/.env`.

все снести (контейнеры)
```bash
docker ps -aq | xargs -r docker rm -f
```

**Для запуска через Docker.** Сервис frontend в корневом Compose закомментирован, поэтому его контейнер запускается отдельно. Освободи порт 3000, если на нём уже работает `npm run dev`.

```bash
docker build -t 67-cards-frontend-local frontend &&
docker run -d --rm --name 67-cards-frontend-local \
  -p 127.0.0.1:3000:3000 \
  -e NUXT_PUBLIC_API_BASE=http://127.0.0.1:16768 \
  67-cards-frontend-local
```

Чтобы обновить этот контейнер после правок, сначала собери образ той же командой `docker build`, затем выполни `docker stop 67-cards-frontend-local` и повтори команду `docker run`.

### 3. Пересобрать только бэкенд после правок

Когда PostgreSQL, MongoDB и Redis уже запущены:

```bash
docker compose --env-file credentials.env build spring-app &&
docker compose --env-file credentials.env up -d --no-deps --no-build spring-app
docker compose --env-file credentials.env logs --tail=100 spring-app
```

При неудачной сборке текущий контейнер продолжит работать. При успешной пересобирается только бэкенд, данные в томах сохраняются. Flyway применяет миграции при старте. Если приложение не поднялось, сначала проверь логи и ошибку миграции.

### 4. Запустить проверки

**Бэкенд в Docker:**

```bash
docker build --target build -t 67-cards-backend-test . &&
docker run --rm 67-cards-backend-test ./gradlew --no-daemon test
```

Тесты с Testcontainers могут быть пропущены, если тестовый контейнер не видит Docker. На Linux с локальным сокетом и разрешённым доступом:

```bash
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock \
  67-cards-backend-test ./gradlew --no-daemon test
```

Для одного класса добавь к команде Gradle `--tests 'полное.имя.Класса'`.

**Фронтенд в Docker:**

```bash
docker build --target build -t 67-cards-frontend-test frontend &&
docker run --rm 67-cards-frontend-test npm run lint
```

### 5. Посмотреть статус или остановить локальные сервисы

Если установлен [LazyDocker](https://github.com/jesseduffield/lazydocker), открой его из корня репозитория с файлом настроек Compose:

```bash
COMPOSE_ENV_FILES=credentials.env lazydocker
```

В PowerShell выполни:

```powershell
$env:COMPOSE_ENV_FILES = 'credentials.env'
lazydocker
```

В панели **Project** нажми **`U`** (заглавную), чтобы запустить Compose. Для просмотра логов выбери `spring-app`. Когда нужно пересобрать бэкенд из исходников, используй команды из раздела 3.

```bash
docker compose --env-file credentials.env ps
docker compose --env-file credentials.env logs --tail=100 spring-app
```

Если фронтенд показывает `Failed to fetch`, проверь, поднялся ли `spring-app` и совпадает ли `NUXT_PUBLIC_API_BASE` с опубликованным адресом API. Если API отвечает, а браузер сообщает об ошибке CORS, проверь `CORS_ALLOWED_ORIGINS` в конфигурации бэкенда.

```bash
docker compose --env-file credentials.env stop
```

Для остановки отдельного Docker-фронтенда используй `docker stop 67-cards-frontend-local`. Для обычной остановки достаточно `stop`. Команда `down -v` удаляет тома с данными.

[Подробности о Docker, подключениях и запуске бэкенда из IDE](docs/DOCKER.md).

## Просмотр баз данных

Для локального просмотра доступны Adminer для PostgreSQL, Compooss для MongoDB и
Zedis Web для Redis. Они находятся в отдельном Compose-файле и не запускаются
при обычном запуске проекта. Из корня проекта с настроенным `credentials.env`
запусти все три:

```bash
docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.db-tools.yml up -d adminer compooss zedis
```

Compose также поднимет PostgreSQL, MongoDB и Redis, если они ещё не запущены.
Первый запуск может потребовать загрузки образов из Docker Hub.

1. **PostgreSQL — [Adminer](http://127.0.0.1:8081/).** Выбери PostgreSQL,
   сервер `postgresql`, а имя пользователя, пароль и базу возьми из
   `POSTGRES_USER`, `POSTGRES_PASSWORD` и `POSTGRES_DB` в `credentials.env`.
   Порт страницы можно изменить через `ADMINER_PORT`.
2. **MongoDB — [Compooss](http://127.0.0.1:8082/).** Подключись к
   `mongodb://mongo:27017/cards`. Порт страницы задаётся через `COMPOOSS_PORT`.
3. **Redis — [Zedis Web](http://127.0.0.1:8083/).** При первом входе создай
   администратора Zedis: одноразовый setup token выведен в журнале контейнера.
   Его можно посмотреть командой:

   ```bash
   docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.db-tools.yml logs zedis
   ```

   В Zedis добавь подключение к Redis: адрес `redis-db`, порт `6379`, база `0`;
   в стандартной конфигурации проекта пароль Redis не задан. Это адрес внутри
   сети Docker, поэтому не заменяй его на `localhost`. Порт страницы можно
   изменить через `ZEDIS_PORT`.

Чтобы сэкономить память, можно запустить только нужный просмотрщик: замени
`adminer compooss zedis` в первой команде на его имя. Для остановки всех трёх
без остановки баз и без удаления данных Zedis выполни:

```bash
docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.db-tools.yml stop adminer compooss zedis
```

Учётная запись и настройки Zedis сохраняются в томе `zedis_data`. Все три
страницы доступны только на `127.0.0.1` этого компьютера. Параметр
`--insecure-cookie` разрешает вход в Zedis по локальному HTTP; не публикуй эту
конфигурацию наружу. `docker compose down -v` удаляет тома, включая данные баз.

## Production

Бэкенд и статический фронтенд публикуются на одном сервере отдельными workflow при пуше в `main` или вручную из этой ветки. Публичный адрес фронтенда — [ssnagin.ssngn.ru/67-cards/](https://ssnagin.ssngn.ru/67-cards/). Настройка Caddy, SSH и переход с GitHub Pages описаны в [инструкции по развёртыванию](docs/DOCKER.md#публикация-статического-фронтенда).
