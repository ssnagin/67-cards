# Frontend и TypeDoc

Frontend расположен в `frontend/app`: Nuxt 4, Vue 3, TypeScript и Tailwind.
Компоненты, composables, утилиты и типы документируются через TSDoc/JSDoc.

## Сгенерированная документация

TypeDoc собирает справочник по `frontend/app/composables`, `frontend/app/utils`,
`frontend/app/types`, `plugins`, `middleware`, `layouts`, `pages` и `app.vue`.
Справочник Vue-компонентов и страниц генерируется скриптом
`docs-portal/scripts/gen-vue-docs.mjs` из JSDoc-комментариев SFC (TypeDoc не
разбирает Single File Components) и доступен в разделе
[Vue-компоненты](/frontend/vue/). Общий результат находится в разделе
[Frontend API](/frontend/).

Пересобрать документацию вручную:

```bash
cd docs-portal && npm run gen:frontend
```

## Проверки

```bash
cd frontend
npm run lint
npm run build
```
