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

Во время синхронизации также генерируется справочник Vue-компонентов
(`docs-portal/scripts/gen-vue-docs.mjs`) из JSDoc-комментариев SFC. Готовая статика
появится в `docs-portal/docs/.vitepress/dist`. Проверка внутренних ссылок:

```bash
npm run check:links
```

## Версионирование

Версия берётся из `package.json` портала или переменной `DOCS_VERSION`. Снимки OpenAPI
хранятся в `docs-portal/snapshots/<version>/openapi.json`. Workflow принимает тег
вида `docs-v0.0.1` или `v0.0.1` и собирает сайт с
`DOCS_BASE=/67-cards/<version>/`. Однако текущий workflow формирует артефакт только
для выбранной версии и перезаписывает список версий; предыдущие версии не сохраняются.
Для настоящего архива версий нужно отдельно реализовать получение прежнего Pages-сайта
или сборку всех версий из доступных исходников. Запуск workflow и публикация GitHub Pages
в этом репозитории не подтверждены.

## GitHub Pages

Workflow `.github/workflows/docs.yml` собирает портал и публикует статику через
`actions/deploy-pages`. В настройках репозитория включите GitHub Pages с источником
**GitHub Actions**. Сайт будет доступен по адресу
`https://ssnagin.github.io/67-cards/`.

## Безопасность

Портал содержит внутреннюю документацию (Javadoc и TypeDoc), поэтому публикуйте его
только в контролируемую среду. Для production-серверов развёртывание выполняется
только с подтверждения владельца.
