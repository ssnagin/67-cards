# Быстрый старт

## Требования

- Docker и Docker Compose — для локального запуска приложения и сборки портала.
- Node.js 24+ и npm — для разработки и пересборки документации.
- Java 25 — для генерации Javadoc и сборки backend вне Docker.

## Запуск приложения

Инструкция по локальному запуску backend, frontend и баз данных находится в корневом
[README.md](https://github.com/ssnagin/67-cards/blob/docs/README.md) и в
[HANDBOOK.md](https://github.com/ssnagin/67-cards/blob/docs/docs/HANDBOOK.md).

Коротко:

```bash
[ -f credentials.env ] || cp credentials.env.example credentials.env
docker compose --env-file credentials.env up -d --build spring-app
cd frontend && npm ci && npm run dev
```

Приложение: `http://127.0.0.1:3000/67-cards/`, API: `http://127.0.0.1:16768`,
Swagger UI: `http://127.0.0.1:16768/swagger-ui/index.html`.

## Сборка документации

```bash
make docs          # сгенерировать Javadoc/OpenAPI/TypeDoc и собрать статический сайт
make docs-serve    # собрать Docker-образ портала и поднять на http://127.0.0.1:4173
make docs-clean    # удалить сгенерированные артефакты портала
```

`make docs-serve` использует Docker: внутри контейнера Nginx раздаёт готовую статику,
снаружи порт `4173` проброшен на `127.0.0.1`.

## Обновление снимка OpenAPI

Запусти локальный backend и сохрани свежую спецификацию:

```bash
curl -fsS http://127.0.0.1:16768/v3/api-docs \
  -o docs-portal/snapshots/0.0.1/openapi.json
```

После этого `make docs` перегенерирует страницы раздела **REST API**.
