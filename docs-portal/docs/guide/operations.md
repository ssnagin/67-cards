# Развёртывание и эксплуатация

## Локальный запуск портала

```bash
make docs-serve
```

Команда собирает Docker-образ `67-cards-docs` (многостадийная сборка: Javadoc backend,
TypeDoc frontend, VitePress) и запускает контейнер Nginx на `http://127.0.0.1:4173`.
Для остановки:

```bash
docker stop 67-cards-docs
```

## Сборка статики без Docker

```bash
cd docs-portal
npm ci
npm run docs:build
```

Готовая статика появится в `docs-portal/docs/.vitepress/dist`. Проверка внутренних
ссылок:

```bash
npm run check:links
```

## Версионирование

Версия берётся из `package.json` портала или переменной `DOCS_VERSION`. Снимки OpenAPI
хранятся в `docs-portal/snapshots/<version>/openapi.json`. Для публикации версии по
тегу создайте тег вида `docs-v0.0.1` (или `v0.0.1`): GitHub Actions соберёт сайт с
`DOCS_BASE=/67-cards/<version>/` и обновит манифест версий.

## GitHub Pages

Workflow `.github/workflows/docs.yml` собирает портал и публикует статику через
`actions/deploy-pages`. В настройках репозитория включите GitHub Pages с источником
**GitHub Actions**. Сайт будет доступен по адресу
`https://ssnagin.github.io/67-cards/`.

## Безопасность

Портал содержит внутреннюю документацию (Javadoc и TypeDoc), поэтому публикуйте его
только в контролируемую среду. Для production-серверов развёртывание выполняется
только с подтверждения владельца.
