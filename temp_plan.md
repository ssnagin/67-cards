# План: добить Javadoc backend (67 Cards)

Дата: 22.12.2026
Ветка: `docs`
Объём: **только Javadoc в коде backend** (документы `docs/` и отчёт не трогаем).

## Текущее состояние (обследование 22.12.2026)

- Backend: 120 Java-файлов, 287 публичных/protected-методов.
- У всех методов есть Javadoc-блоки — устаревшее утверждение отчёта
  `docs/DEEPSEEK_DOCUMENTATION_REPORT.md` о «части контроллеров без Javadoc» не подтвердилось.
- Реальные пробелы (суммарно дают ~100 предупреждений `./gradlew javadoc`):
  1. **16 файлов без Javadoc у объявления класса** (см. список ниже).
  2. **61 метод без `@return`** (ненулевой тип возвращаемого значения).
  3. **57 пропущенных `@param`**.

## Этап 1. Классовый Javadoc — 16 файлов

Формат: краткое описание назначения + `@param`/схема полей для records, как в уже
задокументированных соседних классах (`games/model/play/` частично покрыт).

Список файлов (пути от `backend/src/main/java/`):

- `com/cards/modules/accounts/auth/LoginRequest.java`
- `com/cards/modules/accounts/auth/StatusResponse.java`
- `com/cards/modules/accounts/profile/UserResponse.java`
- `com/cards/modules/content/card/CardSide.java`
- `com/cards/modules/content/deck/CreateDeckRequest.java`
- `com/cards/modules/content/deck/GameModeRequest.java`
- `com/cards/modules/content/deck/UpdateDeckRequest.java`
- `com/cards/modules/games/model/play/Adjustment.java`
- `com/cards/modules/games/model/play/AuctionBid.java`
- `com/cards/modules/games/model/play/AuctionLot.java`
- `com/cards/modules/games/model/play/AuctionState.java`
- `com/cards/modules/games/model/play/ImageRef.java`
- `com/cards/modules/games/model/play/PlayerScore.java`
- `com/cards/modules/games/model/play/RouletteBet.java`
- `com/cards/modules/games/model/play/RouletteState.java`
- `com/cards/modules/games/model/play/View.java`

## Этап 2. Добавить `@return` — 61 метод

Топ файлов по количеству:

| Файл | Кол-во |
|---|---|
| `games/api/PlayController.java` | 10 |
| `games/model/GameModels.java` | 8 |
| `games/model/LobbyModels.java` | 6 |
| `games/persistence/PlayRepository.java` | 4 |
| `games/engine/AvatarRegistry.java` | 2 |
| `content/deck/DeckCategoryController.java` | 2 |
| остальные 29 файлов | по 1 |

Формулировки — по смыслу метода, не шаблонные («возвращает …» с указанием сути).

## Этап 3. Добавить `@param` — 57 мест

Топ файлов:

| Файл | Кол-во |
|---|---|
| `games/model/GameModels.java` | 20 |
| `games/model/LobbyModels.java` | 9 |
| `games/engine/LobbyService.java` | 5 |
| `commons/web/GlobalExceptionHandler.java` | 5 |
| `games/api/PlayController.java` | 2 |
| `games/model/play/BoardQuestion.java` | 2 |
| остальные | по 1 |

## Этап 4. Проверка (обязательно после каждого этапа)

```bash
cd backend && ./gradlew --no-daemon compileJava   # поведение не меняется, только комментарии
cd backend && ./gradlew --no-daemon javadoc       # предупреждения: было ~100 → цель ~0
```

Критерий готовности:

- [ ] 0 предупреждений Javadoc о неполных комментариях (или обоснованный остаток);
- [ ] `compileJava` без ошибок;
- [ ] правки только в комментариях — ни одной строки исполняемого кода;
- [ ] Javadoc-тексты на русском, в едином стиле с уже существующими;
- [ ] `docs/` и `DEEPSEEK_DOCUMENTATION_REPORT.md` не изменялись (вне объёма).

## Организация работ

- Механическая часть (этапы 1–3) может делегироваться `local-coder` — не более
  одного субагента за раз, по образцу уже задокументированных классов.
- Основной агент: проверка результата (`compileJava`, `javadoc`), выборочная
  вычитка текстов, финальный отчёт.
- Коммит: один или несколько коммитов вида `docs(backend): javadoc ...` — по
  согласованию с владельцем.

## Вне объёма (отложено по решению владельца 22.12.2026)

- Обновление `docs/DEEPSEEK_DOCUMENTATION_REPORT.md` (устаревшие «Известные
  ограничения»).
- Сверка `docs/architecture/02-backend.md` с кодом.
- Frontend: 61 Vue-компонент и 11 страниц без TypeDoc (отдельная задача).
