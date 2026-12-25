# Запуск backend и инфраструктуры

Основная конфигурация — `docker-compose.yml` в корне проекта. Для локального запуска фронтенда вместе с бэкендом есть дополнение `docker-compose.local.yml`.
Отдельный `backend/compose.yaml`, запускавший PostgreSQL 17 на порту 5433,
удалён как дубликат.

## Подготовка и запуск

Для демонстрационных данных задайте `DEMO_ENABLED=true` и `DEMO_PASSWORD`
из 8–72 символов в `credentials.env` до запуска backend. При первом запуске
создаются пользователь `demo@example.invalid`, коллекция викторины и
опубликованное мероприятие с викториной, рынком прогнозов, «Своей игрой»,
аукционом, рулеткой и кейсом. «Своя игра» настроена на выбор вопроса голосованием;
режим можно изменить в редакторе. Уже завершённая демонстрация автоматически не
перезаписывается, чтобы сохранить изменения пользователя. Если пользователь
с такой почтой уже существует и не помечен как демонстрационный, данные не изменяются.
При повторном запуске незавершённое заполнение продолжается. Для изображений
демонстрации должны быть настроены доступ к Garage и кодировщик `cwebp`.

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

MongoDB закреплена на образе `mongo:7`: `mongo:8` на Raspberry Pi 5 (ARM64 с 39-битным
виртуальным адресным пространством) падает при старте с ошибкой tcmalloc
`mmap failed` / `Out of memory trying to allocate internal tcmalloc data`.

Garage запускается в односерверном режиме. Перед запуском добавьте в
`credentials.env` значение `GARAGE_RPC_SECRET`, созданное командой
`openssl rand -hex 32`. Метаданные и объекты сохраняются в томах
`garage_meta` и `garage_data`. Для доступа к S3 создайте бакет и ключ через
`docker compose --env-file credentials.env exec garage /garage` согласно
[руководству Garage](https://garagehq.deuxfleurs.fr/documentation/quick-start/).
Одна копия данных не обеспечивает отказоустойчивость, поэтому необходимы
внешние резервные копии.
Backend использует бакет `cards-images` и переменные `GARAGE_ACCESS_KEY` и
`GARAGE_SECRET_KEY`. В Compose адрес сервиса задан как `http://garage:3900`.
Для новой установки после запуска Garage создайте бакет и ключ, затем выдайте
ключу доступ. Команда создания ключа показывает секрет, его необходимо сохранить
в `credentials.env`, не публикуя в репозитории.

```bash
docker compose --env-file credentials.env exec garage /garage bucket create cards-images
docker compose --env-file credentials.env exec garage /garage key create cards-backend
docker compose --env-file credentials.env exec garage /garage bucket allow --read --write --key ИДЕНТИФИКАТОР_КЛЮЧА cards-images
```

Укажите выданные значения в `GARAGE_ACCESS_KEY` и `GARAGE_SECRET_KEY` до запуска
backend. Локальный демонстрационный пароль хранится в `DEMO_PASSWORD`, вход
выполняется с адресом `demo@example.invalid`.

Изображения сохраняются в бакете с разделением по коллекциям и играм. Backend
проверяет доступ к ним, а игрокам выдаёт только изображение текущего раунда.
Поддерживаются JPEG и PNG до 10 МиБ и 20 миллионов пикселей. Backend удаляет
метаданные при декодировании и преобразует изображение в WebP с помощью `cwebp`.
В образе backend кодировщик устанавливается автоматически. Для запуска из IDE
он должен быть установлен отдельно. Одновременно обрабатывается до двух изображений.
Для видео раскрытия рынка поддерживается MP4 с видеопотоком H.264, размером до
50 МиБ и длительностью от 1 секунды до 5 минут. Видео хранится в том же приватном
бакете Garage, а формат и длительность проверяет `ffprobe`: он устанавливается
в Docker-образ вместе с `ffmpeg`, при запуске из IDE нужен в PATH отдельно.
При показе файл передаётся потоком владельцу презентации; загрузки ограничены
двумя одновременно. Неиспользуемые видеообъекты пока автоматически не удаляются.
Замена или удаление изображения из карточки пока не удаляет старый объект из Garage,
поскольку на него может ссылаться опубликованная версия игры. Удаление неиспользуемых
объектов и резервное копирование требуют отдельной настройки.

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
В `redis.conf` задан `maxmemory 256mb` и политика `allkeys-lru`: при заполнении
Redis вытесняет давно не используемые ключи. Это начальный лимит кэша, а не жёсткий
предел памяти процесса; его следует проверить под нагрузкой с запасом для служебной памяти.

Ведущий задаёт автоматический переход после ответа викторины и задержку от 3 до
120 секунд в общих настройках игры. Эти значения сохраняются в черновике и
публикуемой версии, а новое лобби получает их при создании. В лобби и во время
игры можно изменить настройки текущей сессии независимо от сценария, в том числе
сохранить задержку при выключенном переходе. Переход выполняет серверный
планировщик, поэтому он сохраняется после перезапуска backend. Исход рынка
прогнозов по-прежнему выбирает ведущий. При открытии другой игры можно подтвердить
закрытие активной сессии. Закрытие и открытие новой комнаты проходят в одной транзакции.

После раскрытия ответа показываются правильный вариант и рейтинг. Изменения баллов
берутся из серверного журнала текущего раунда. Их появление анимируется один раз за
показ результата, при настройке уменьшения движения анимация отключается.

Форма создания коллекции предлагает два шаблона для каждого режима. Карточки
заполняются пакетным запросом с проверкой прав владельца. Подборки можно редактировать
после создания. При ошибке заполнения созданная коллекция сохраняется, а интерфейс
предлагает проверить её содержимое.

Рабочее пространство кэширует первую страницу списка коллекций по времени правки отдельно для
каждого владельца на 10 минут. Создание, изменение и удаление коллекции или карточки сбрасывают ключ.
При сбое Redis рабочее пространство читает список из MongoDB.

Запланированный потребитель Redis в игровом модуле — снимок состояния активной комнаты с версией и TTL
для переподключений. Данные о присутствии можно хранить отдельно с коротким TTL. Принятые команды,
ставки, дедлайны и журнал баллов хранятся в PostgreSQL, откуда восстанавливается снимок.
Опубликованный текст вопроса, варианты и правило ответа кэшируются в Redis на 10 минут;
при недоступности Redis они читаются из PostgreSQL. Правильные и личные ответы в этом кэше не хранятся.

Колоды и карточки хранятся в MongoDB, пользователи — в PostgreSQL.
Для локального просмотра MongoDB, PostgreSQL и Redis доступны [Compooss, Adminer и Zedis Web](../README.md#просмотр-баз-данных). Они запускаются через отдельный локальный Compose-файл. Zedis хранит локальную учётную запись и настройки в томе `zedis_data`; его HTTP-порт привязан только к localhost.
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

## Полный сброс локальных данных

Если после правки уже применённых Flyway-миграций backend падает с
`Migration checksum mismatch`, для локального окружения можно пересоздать данные
с нуля. Это **уничтожает** локальные PostgreSQL, MongoDB, Garage и Redis:

```bash
docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.db-tools.yml down -v --remove-orphans
# redis_data — bind-каталог, а не том Compose, и очищается отдельно
docker run --rm -v "$PWD/redis_data:/data" alpine sh -c 'rm -rf /data/* /data/.[!.]* /data/..?*'
docker compose --env-file credentials.env -f docker-compose.yml -f docker-compose.db-tools.yml up -d --build

# После пересоздания Garage заново создаём бакет и импортируем ключ из credentials.env
set -a; . ./credentials.env; set +a
docker compose --env-file credentials.env exec -T garage /garage bucket create cards-images
docker compose --env-file credentials.env exec -T garage /garage key import --yes -n cards-backend "$GARAGE_ACCESS_KEY" "$GARAGE_SECRET_KEY"
docker compose --env-file credentials.env exec -T garage /garage bucket allow --read --write --owner --key cards-backend cards-images
```

Правильное решение для уже применённых миграций — не редактировать их, а добавлять
новую миграцию `V<N>__...sql`. `V1__baseline.sql` после изменения применённой версии
требует `flyway repair` или полного сброса локальной БД.

## Локальный запуск backend без Docker

Для отладки из IDE достаточно поднять только БД:

```bash
docker compose --env-file credentials.env up -d postgresql mongo
```

Spring не читает `backend/.env` автоматически. Переменные нужно передать
процессу: `POSTGRES_PORT` (опубликованный порт из `credentials.env`),
`POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`, `JWT_SECRET` (при необходимости `JWT_ACCESS_TTL`, `JWT_REFRESH_TTL`),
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
Базовый путь статической сборки — `/67-cards/`.

## Игра с разных устройств

Адрес `127.0.0.1` обозначает само устройство: телефон не сможет открыть API на этом адресе компьютера. Для игроков на разных устройствах нужен доступный им HTTPS-адрес фронтенда и API. Можно использовать обратный прокси на одном хосте: направить путь `/api/` на `127.0.0.1:16768`, а `/67-cards/` — на фронтенд. Задайте фронтенду `NUXT_PUBLIC_API_BASE` как HTTPS-источник этого прокси и разрешите источник страницы в `CORS_ALLOWED_ORIGINS`. Ссылка приглашения формируется из адреса страницы ведущего, поэтому открывайте её именно через общий адрес. HTTPS нужен также для защищённых браузерных API, используемых при входе игрока. Стандартные настройки Compose и Nuxt слушают только localhost и сами по себе не публикуют сервис в локальной сети. Настройку production-сервера выполняют только с подтверждения владельца.

## Обновление backend

### История миграций

Все изменения схемы схлопнуты в один файл `db/migration/V1__baseline.sql`:
он содержит актуальную схему целиком, включая выбор вопроса и голосование в
«Своей игре», preset outcome и видео рынка, рулетку, кейс и остальные механики.
Старые цепочки и каталог `db/legacy-migration` удалены; совместимость со старыми
базами не поддерживается. Для существующей локальной или стендовой базы со
старой историей Flyway пересоздайте базу (проект ещё не выведен в продакшен).
После применения baseline файл не редактируется: изменения схемы оформляются
новыми миграциями `V2__*.sql`, `V3__*.sql` и далее.

Workflow запускается при push в `main` и вручную из этой ветки в окружении GitHub `production`.
Укажите `JWT_SECRET` в секретах GitHub и сохраните текущее значение ключа
при обновлении. GitHub Runner выполняет `./gradlew clean bootJar` в `backend`
и передаёт `backend/build/libs/app.jar` вместе с конфигурацией. В архиве
[`deploy/Dockerfile.runtime`](../deploy/Dockerfile.runtime) получает имя `Dockerfile`.
На VPS Compose упаковывает готовый JAR в образ с Java 25, cwebp и ffmpeg до обновления
контейнеров. Flyway создаёт таблицу пользователей на чистой БД и заполняет
отсутствующие имена существующих пользователей до установки `NOT NULL`.
Перед первым обновлением существующей БД сделайте резервную копию.

После `docker compose up` workflow сам инициализирует Garage (идемпотентно, можно
запускать на чистых томах и при каждом деплое): ждёт готовности S3, при необходимости
назначает layout узла, создаёт бакет `cards-images`, импортирует ключ из секретов
`GARAGE_ACCESS_KEY`/`GARAGE_SECRET_KEY` как `cards-backend` и выдаёт ему права
`--read --write --owner` на бакет. Поэтому для деплоя в GitHub нужны секреты
`GARAGE_RPC_SECRET`, `GARAGE_ACCESS_KEY`, `GARAGE_SECRET_KEY`; ручное создание
бакета и ключа после пересоздания томов на проде больше не требуется.

### Ручное развёртывание backend через GitHub Actions

Workflow `Deploy Spring Boot backend` запускается автоматически при пуше в `main`
(и вручную через Actions → Run workflow с ветки `main`). Для запуска настройте
в окружении `production` или в репозитории секреты `HOST`, `USERNAME`, `SSH_KEY`,
`PORT`, `SSH_PASSPHRASE` (если ключ защищён), `POSTGRES_USER`, `POSTGRES_PASSWORD`,
`POSTGRES_DB`, `JWT_SECRET`, `GARAGE_RPC_SECRET`, `GARAGE_ACCESS_KEY`,
`GARAGE_SECRET_KEY`. В необязательной переменной Actions `CORS_ALLOWED_ORIGINS` можно задать
дополнительные источники через запятую. Ключи Garage должны соответствовать
уже созданным бакету и ключу доступа; постоянные секреты нельзя менять при каждом
запуске. На сервере заранее необходимы Docker и Compose. Перед первым запуском
проверьте совместимость Flyway и подготовьте резервные копии данных.

Пакет содержит `garage.toml`; проверка Compose и сборка образа выполняются до
обновления контейнеров. Запуск workflow изменяет production и требует предварительного
подтверждения владельца.

## Публикация статического фронтенда

[Workflow фронтенда](../.github/workflows/frontend.yml) запускается при пуше в `main` и вручную из этой ветки. GitHub-hosted runner выполняет `npm ci`, `npm run lint` и `npm run generate` на Node 24. На сервер передаётся только архив `frontend/.output/public`. Caddy читает статику из `/var/www/67-cards/current`.

Фронтенд открывается на [ssnagin.ssngn.ru/67-cards/](https://ssnagin.ssngn.ru/67-cards/) и вызывает API по адресу `https://backend-ssnagin.ssngn.ru/67-cards`. Spring Security всегда разрешает запросы с `https://ssnagin.ssngn.ru` и `https://ssnagin.github.io`. Значения из `CORS_ALLOWED_ORIGINS` дополняют этот список.

### Настройка перед первым запуском

1. После подтверждения владельца проверьте, что DNS `ssnagin.ssngn.ru` указывает на сервер и его HTTPS-сертификат покрывает этот домен. В окружении GitHub `production` используйте SSH-секреты бэкенда (`HOST`, `USERNAME`, `SSH_KEY`, `PORT`, при необходимости `SSH_PASSPHRASE`). Для дополнительной проверки SSH-сервера можно задать переменную `SSH_HOST_FINGERPRINT` с отпечатком его публичного ключа (`SHA256:…`), полученным по доверенному каналу, например командой `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` из консоли сервера.
2. От имени `root` подготовьте каталог публикации. Подставьте имя SSH-пользователя из `USERNAME` вместо `deploy_user`. Workflow создаёт подкаталог `releases` при первом запуске. Если он уже существует, SSH-пользователю нужна запись в оба каталога.

   ```sh
   install -d -m 0755 -o deploy_user /var/www/67-cards /var/www/67-cards/releases
   install -m 0644 deploy/67-cards.caddy /etc/caddy/67-cards.caddy
   ```

3. В существующем блоке Caddy для `ssnagin.ssngn.ru` добавьте `import /etc/caddy/67-cards.caddy`. Если блока ещё нет, заведите его для этого домена с рабочей настройкой TLS. Импорт перенаправляет `/67-cards` на `/67-cards/` и отдаёт `200.html` при прямом открытии вложенной страницы SPA.

   В Alpine Linux с OpenRC выполните от имени `root`.

   ```sh
   rc-service caddy checkconfig && rc-service caddy reload
   ```

4. Опубликуйте изменения в `main`. Первый запуск обоих workflow подготовит фронтенд и применит новый источник CORS. Фронтенд проверяет по HTTPS главную страницу, прямой вход на вложенный маршрут и JS-файл. После запуска бэкенда проверьте, что preflight ниже возвращает заголовок `Access-Control-Allow-Origin: https://ssnagin.ssngn.ru`.

   ```bash
   curl -fsSi --max-time 15 -X OPTIONS \
     -H 'Origin: https://ssnagin.ssngn.ru' \
     -H 'Access-Control-Request-Method: POST' \
     -H 'Access-Control-Request-Headers: content-type' \
     https://backend-ssnagin.ssngn.ru/67-cards/api/auth/login
   ```

5. После проверки адреса снимите старый сайт с публикации в GitHub Pages, если он ещё доступен. Workflow `github_pages.yml` удалён из репозитория.

Каждая публикация распаковывает сборку в отдельный каталог и атомарно переключает ссылку `current` после проверки файлов. Предыдущий каталог сохраняется для отката. Каталоги старше недели, кроме текущего и предыдущего, удаляются при очередной публикации. Для отката приостановите запуск workflow и переключите ссылку `current` на нужный каталог тем же способом.

```bash
cd /var/www/67-cards
ln -s releases/release.XXXXXXXX .rollback
mv -Tf .rollback current
```
