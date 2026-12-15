# Запуск backend и инфраструктуры

Основная конфигурация — `docker-compose.yml` в корне проекта. Для локального запуска фронтенда вместе с бэкендом есть дополнение `docker-compose.local.yml`.
Отдельный `backend/compose.yaml`, запускавший PostgreSQL 17 на порту 5433,
удалён как дубликат.

## Подготовка и запуск

В корне скопируйте `credentials.env.example` в `credentials.env`, заполните
параметры PostgreSQL и добавьте `JWT_SECRET` для подписи токенов.
Ключ должен быть в Base64 и после декодирования содержать минимум 32 байта.
Сгенерировать значение можно командой `openssl rand -base64 32`.
Храните его в `credentials.env`; Compose проверяет наличие непустого значения
до запуска контейнеров. Не меняйте ключ при каждом запуске: его замена
делает ранее выданные JWT недействительными.
Dockerfile собирает JAR из исходников внутри образа с JDK 25. При первой
сборке Docker потребуется доступ к Gradle и Maven Central для загрузки зависимостей.
Перед запуском Gradle Dockerfile приводит окончания строк `gradlew` к LF, чтобы сборка
работала и с рабочей копией Windows, где Git может использовать CRLF.

```bash
docker compose --env-file credentials.env config --quiet
docker compose --env-file credentials.env up -d --build
```

Для отдельного запуска тестов backend используйте `cd backend && ./gradlew test`.

Для просмотра логов:

```bash
docker compose --env-file credentials.env logs --tail=100 spring-app
```

## Сервисы и подключения

Garage запускается в односерверном режиме. Перед запуском добавьте в
`credentials.env` значение `GARAGE_RPC_SECRET`, созданное командой
`openssl rand -hex 32`. Метаданные и объекты сохраняются в томах
`garage_meta` и `garage_data`. Для доступа к S3 создайте бакет и ключ через
`docker compose --env-file credentials.env exec garage /garage` согласно
[руководству Garage](https://garagehq.deuxfleurs.fr/documentation/quick-start/).
Backend пока не подключён к S3. Одна копия данных не обеспечивает
отказоустойчивость, поэтому необходимы внешние резервные копии.

| Сервис | Адрес с хоста | Адрес в сети Compose |
|---|---|---|
| Backend | `127.0.0.1:16768` | `spring-app:8080` |
| Garage S3 | `127.0.0.1:3900` по умолчанию | `garage:3900` |
| PostgreSQL | `127.0.0.1:5432` по умолчанию | `postgresql:5432` |
| MongoDB | `127.0.0.1:27017` по умолчанию | `mongo:27017` |
| Redis | `127.0.0.1:6379` по умолчанию | `redis-db:6379` |

`POSTGRES_PORT`, `MONGO_PORT` и `REDIS_PORT` меняют только опубликованные порты хоста.
Backend использует внутренние адреса и ожидает успешных healthcheck PostgreSQL и MongoDB.
Его внутренний `SERVER_PORT` закреплён на 8080 для соответствия пробросу порта.

Redisson подключается к одному экземпляру Redis при первой операции. В Compose адрес клиента задают
`APP_REDIS_HOST=redis-db` и `APP_REDIS_PORT=6379`. При запуске Spring из IDE передайте
`REDIS_HOST` и `REDIS_PORT` из `credentials.env` в окружение процесса. По умолчанию клиент
использует `localhost:6379`. Redis имеет собственный healthcheck, а запуск Spring от него не зависит.

Рабочее пространство кэширует первую страницу списка коллекций по времени правки отдельно для
каждого владельца на 10 минут. Создание, изменение и удаление коллекции или карточки сбрасывают ключ.
При сбое Redis рабочее пространство читает список из MongoDB.

Запланированный потребитель Redis в игровом модуле — снимок состояния активной комнаты с версией и TTL
для переподключений. Данные о присутствии можно хранить отдельно с коротким TTL. Принятые команды,
ставки, дедлайны и журнал баллов хранятся в PostgreSQL, откуда восстанавливается снимок.

Колоды и карточки хранятся в MongoDB, пользователи — в PostgreSQL.
Для локального просмотра MongoDB и PostgreSQL доступны [Compooss и Adminer](../README.md#просмотр-баз-данных). Они запускаются через отдельный локальный Compose-файл.
Backend подключается к Mongo через `SPRING_MONGODB_URI` (`mongodb://mongo:27017/cards`).
Важно: в Spring Boot 4 параметры подключения перенесены в `spring.mongodb.*`;
устаревший `spring.data.mongodb.uri` игнорируется и молча уводит приложение в базу `test`.

## Данные и объединение конфигураций

Сохранены версия PostgreSQL и том `postgres_data` корневого Compose,
включая прежнюю точку монтирования `/var/lib/postgresql/18/docker`.
Данные MongoDB сохраняются в томе `mongo_data`.
Redis сохраняет данные в `./redis_data`.

Прежний Compose из `backend` использовал собственный том другого Compose-проекта
и PostgreSQL 17. Его данные автоматически не переносятся в корневую БД.
Если там есть нужные данные, требуется отдельный перенос через dump/restore;
подключать каталог PostgreSQL 17 напрямую к PostgreSQL 18 нельзя.
При обычном обновлении не используйте `down -v`: эта команда удаляет том БД.

Исправлен запуск JAR: `java -jar app.jar`. Ранее `java jar app.jar`
завершался с `ClassNotFoundException: jar`, а `restart: on-failure`
вызывал повторные запуски контейнера.

## Локальный запуск backend без Docker

Для отладки из IDE достаточно поднять только БД:

```bash
docker compose --env-file credentials.env up -d postgresql mongo
```

Spring не читает `backend/.env` автоматически. Переменные нужно передать
процессу: `POSTGRES_PORT` (опубликованный порт из `credentials.env`),
`POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`, `JWT_SECRET`,
`SPRING_MONGODB_URI=mongodb://localhost:27017/cards`.
По умолчанию backend слушает 8080; порт 16768 публикует Compose.

В PowerShell из папки `backend` можно загрузить переменные из корневого файла
перед `./gradlew bootRun`:

```powershell
Get-Content ..\credentials.env | ForEach-Object {
    if ($_ -match '^\s*([^#=]+)=(.*)$') {
        Set-Item -Path "Env:$($matches[1])" -Value $matches[2]
    }
}
./gradlew bootRun
```

## Nuxt в локальном Compose

`frontend/Dockerfile` выполняет `npm ci` и `npm run build` на Node 24,
затем переносит только `.output` в runtime-образ. Сервер запускается
от пользователя `node` на порту 3000. Локальные node_modules, .env и
результаты прежних сборок исключены из контекста Docker.

Чтобы локально собрать и запустить фронтенд вместе с бэкендом и базами, подключите дополнение:

```bash
docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.local.yml up -d --build
```

Откройте фронтенд на `http://127.0.0.1:3001`. Порт можно изменить через `LOCAL_FRONTEND_PORT`. Его API доступен на
`http://127.0.0.1:16768`. Для запуска Nuxt отдельно укажите
`NUXT_PUBLIC_API_BASE` в `frontend/.env` с адресом запущенного бэкенда.
Базовый путь GitHub Pages — `/67-cards/`.

## Игра с разных устройств

Адрес `127.0.0.1` обозначает само устройство: телефон не сможет открыть API на этом адресе компьютера. Для игроков на разных устройствах нужен доступный им HTTPS-адрес фронтенда и API. Можно использовать обратный прокси на одном хосте: направить путь `/api/` на `127.0.0.1:16768`, а `/67-cards/` — на фронтенд. Задайте фронтенду `NUXT_PUBLIC_API_BASE` как HTTPS-источник этого прокси и разрешите источник страницы в `CORS_ALLOWED_ORIGINS`. Ссылка приглашения формируется из адреса страницы ведущего, поэтому открывайте её именно через общий адрес. HTTPS нужен также для защищённых браузерных API, используемых при входе игрока. Стандартные настройки Compose и Nuxt слушают только localhost и сами по себе не публикуют сервис в локальной сети. Настройку production-сервера выполняют только с подтверждения владельца.

## Обновление backend

Workflow запускается вручную из `main` в окружении GitHub `production`.
Укажите `JWT_SECRET` в секретах GitHub и сохраните текущее значение ключа
при обновлении. Workflow проверяет Compose и собирает образ до обновления
контейнеров. Flyway создаёт таблицу пользователей на чистой БД и заполняет
отсутствующие имена существующих пользователей до установки `NOT NULL`.
Перед первым обновлением существующей БД сделайте резервную копию.
