# Backend и Javadoc

Исходники backend находятся в `backend/src/main/java`. Javadoc ведётся на русском
языке; покрытие пока неполное. Список оставшихся областей и актуальный статус
проверок смотри в [отчёте по документации](/wiki/DEEPSEEK_DOCUMENTATION_REPORT).

## Сгенерированный Javadoc

<script setup>
import { withBase } from 'vitepress'
</script>

<a :href="withBase('/javadoc/index.html')" target="_blank" rel="noreferrer">Открыть Javadoc backend в новой вкладке</a>

Если Javadoc ещё не сгенерирован, выполни:

```bash
cd backend && ./gradlew javadoc
```

После этого `make docs` скопирует HTML-выдачу в портал.

## REST API

Интерактивное описание API доступно в разделе [REST API](/api/), а исходный JSON —
по ссылке [`/api/openapi.json`](/api/openapi.json). В Swagger UI локального backend
спецификация доступна по адресу `http://127.0.0.1:16768/swagger-ui/index.html`.

## Сборка и тесты

```bash
cd backend
./gradlew compileJava
./gradlew test
./gradlew javadoc
```
