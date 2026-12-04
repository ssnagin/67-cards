# Текущая модель хранения

Снимок по исходному коду на 30 ноября 2026 года; фактические базы и их содержимое не проверялись.

```mermaid
erDiagram
    USERS ||--o{ DECKS : "id → ownerId (логическая ссылка)"
    DECKS ||--o{ CARDS : "id → deckId (логическая ссылка)"
    CARDS ||--o| FRONT : содержит
    CARDS ||--o| BACK : содержит
    FRONT ||--o{ BLOCKS : содержит
    BACK ||--o{ BLOCKS : содержит
    USERS {
        bigint id PK
        string email UK
        string username
        string password_hash
        string role
        timestamp created_at
    }
    DECKS {
        string id PK
        bigint ownerId
        string title
        string description
        boolean isPublic
        timestamp createdAt
        timestamp updatedAt
    }
    CARDS {
        string id PK
        string deckId
    }
    BLOCKS {
        string type
        string content
        string fileId
        string url
        object data
    }
```

`users` — PostgreSQL; `decks` и `cards` — коллекции MongoDB. Стороны и блоки вложены в документ карточки, а не являются самостоятельными коллекциями. Связи по идентификаторам не являются внешними ключами: их обрабатывает приложение. `ownerId` и `deckId` индексируются. Удаление набора сервисом удаляет его карточки; удаление аккаунта сначала удаляет его материалы из MongoDB, затем пользователя из PostgreSQL. Общей атомарной транзакции между хранилищами нет.

Доступ к закрытому набору предоставлен владельцу, к публичному — на чтение; запись разрешена владельцу. Redis настроен в окружении, но код пока его не использует. Модель [ER2](generated/ER2-notes.md) — отдельная проектная модель PostgreSQL, не применённая схема текущей реализации; старые JSON в `nosql` являются эскизами.

## Удаление игрового хранилища

Flyway V4 удаляет 46 игровых таблиц, функции и типы из V3 после проверки, что игровые таблицы пусты. При наличии данных миграция завершится ошибкой и PostgreSQL откатит транзакцию. V3 сохраняется для проверки истории Flyway. Рабочие данные пользователей остаются в PostgreSQL, колоды и карточки хранятся в MongoDB.
