# Frontend и TypeDoc

Frontend расположен в `frontend/app`: Nuxt 4, Vue 3, TypeScript и Tailwind.
Компоненты, composables, утилиты и типы документируются через TSDoc/JSDoc.

## Сгенерированная документация

TypeDoc собирает справочник по `frontend/app/composables`, `frontend/app/utils`
и `frontend/app/types`. Результат находится в разделе [Frontend API](/frontend/).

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
