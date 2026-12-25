# 05. Фронтенд

Раздел описывает клиентское приложение 67 Cards: стек и конфигурацию Nuxt, структуру каталогов, роутинг, слой работы с API, аутентификацию, интеграцию с прокси и Tuna, игровые панели, общий экран презентации, редакторы коллекций и игр, дизайн-систему, работу с медиа и ограничения сборки/проверок. Все утверждения ниже сверены с текущим кодом в `frontend/`; спорные или исторические моменты отмечены отдельно.

## 5.1. Назначение и стек

Фронтенд — одностраничное приложение (SPA) на Nuxt 4 с отключённым серверным рендерингом. Оно обслуживает три пользовательских контура:

| Контур | Кто пользователь | Основные маршруты |
|---|---|---|
| Рабочее пространство автора/ведущего | Авторизованный пользователь с access/refresh-сессией | `/cards`, `/decks/:id`, `/games`, `/games/:id`, `/sessions/:id`, `/user/profile` |
| Игрок | Гость по коду комнаты или авторизованный пользователь; в игре используется отдельный player-token | `/join` |
| Общий экран | Авторизованный ведущий открывает презентацию в отдельном окне/на большом экране | `/sessions/:id/display` |

Стек (`frontend/package.json`):

| Группа | Пакеты и версии |
|---|---|
| Фреймворк | `nuxt ^4.1.3`, `vue ^3.5.44`, `vue-router ^5.4.0`, TypeScript `^6.0.3`, `vue-tsc ^3.3.14` |
| UI | `@nuxt/ui ^2.22.3`, `@nuxtjs/tailwindcss ^6.14.0`, `@nuxt/icon ^2.5.1`, `@nuxt/image ^2.2.0`, `@nuxt/scripts ^1.3.12` |
| Аутентификация | `@sidebase/nuxt-auth ^1.4.0` |
| Редактор | `@tiptap/* ^3.35.1` (core, vue-3, starter-kit, extension-table, extension-placeholder, extension-drag-handle, pm, suggestion), `dompurify ^3.5.0`, `markdown-it ^15.0.3` |
| Прочее | `qrcode ^1.5.4`, `@floating-ui/dom ^1.8.0`, `nuxt-security ^2.7.0`, `@nuxt/eslint ^1.17.0` |
| Dev | `eslint` через `@nuxt/eslint`, `typescript`, `vue-tsc` |

Иконки — локальные SVG Font Awesome Free 7.3.1 в `frontend/app/assets/icons/` (solid/regular), компилируются в компонент `AppIcon` через `?raw`-импорты; webfont-иконки не используются.

## 5.2. Конфигурация Nuxt

Основные параметры заданы в [`frontend/nuxt.config.ts`](../../frontend/nuxt.config.ts):

| Параметр | Значение | Назначение |
|---|---|---|
| `ssr` | `false` | Приложение полностью клиентское (SPA); статическая генерация даёт `index.html` + `200.html` |
| `app.baseURL` | `"/67-cards/"` | Приложение публикуется под подпутём; в CI переопределяется `NUXT_APP_BASE_URL=/67-cards/` |
| `runtimeConfig.public.apiBase` | `""` | Базовый адрес API; пустое значение означает «тот же origin через прокси Nuxt»; переопределяется `NUXT_PUBLIC_API_BASE` |
| `colorMode` | `preference: 'light'`, `fallback: 'light'`, `classSuffix: ''` | Светлая ретро-тема принудительно; тёмные варианты Nuxt UI по ОС не включаются |
| `css` | `~/assets/css/main.css` | Единая точка входа стилей (сам импортирует `fonts.css`) |
| `modules` | tailwindcss, `@nuxt/ui`, eslint, icon, image, scripts, `@sidebase/nuxt-auth`, `nuxt-security` | |
| `tailwindcss.exposeConfig` | `true` | Доступ к конфигу Tailwind из рантайма |
| `experimental.payloadExtraction` | `false` | Отключено извлечение payload для статики |
| `devServer` | `host: '127.0.0.1'`, `port: 3000` | Dev-сервер слушает только IPv4, чтобы обойти расхождение `localhost` → `::1` на Windows |
| `vite.server.allowedHosts` | `['tmc2co-159-195-114-1.a.2na.am', '.2na.am']` | Разрешает Host-заголовки туннелей Tuna для Vite dev-сервера |
| `routeRules['/api/**']` | `{ proxy: 'http://127.0.0.1:16768/api/**' }` | Прокси API через Nuxt dev-сервер (один порт 3000 для фронта и API) |
| `postcss` | `tailwindcss/nesting` с отключением встроенного плагина | Вложенный CSS в Tailwind |
| `security` | `csrf: false`, CSP `img-src 'self' data: blob:`, `media-src 'self' blob:` | Аутентификация по JWT в заголовке, cookie-сессии для API не используются; медиа приходит через blob URL |

Блок `auth` (NuxtAuth, см. [`frontend/nuxt.config.ts`](../../frontend/nuxt.config.ts)):

- `baseURL: ''` — реальный адрес подставляется в рантайме плагином `00.auth-config.ts` из `runtimeConfig.public.apiBase`;
- `disableInternalRouting: true` — собственные middleware и страницы входа/регистрации, встроенные редиректы NuxtAuth отключены;
- `sessionRefresh: { enableOnWindowFocus: false, enablePeriodically: false }` — встроенный таймер отключён, обновлением управляет собственный single-flight планировщик `01.auth-refresh.client.ts`;
- `provider.type: 'local'` с `pages.login: '/auth/login'`;
- endpoints: `signIn` → `POST /api/auth/login`, `signUp` → `POST /api/auth/register`, `signOut` → `POST /api/auth/logout`, `getSession` → `GET /api/users/me`, а также `refresh` → `POST /api/auth/refresh`;
- токены ответа: access — `/accessToken` (cookie `67cards.token`, `maxAgeInSeconds: 900`), refresh — `/refreshToken` (cookie `67cards.refresh`, `maxAgeInSeconds` 30 дней), `sameSiteAttribute: 'lax'`; `refreshOnlyToken: false` — при refresh ожидается полный ответ с access и refresh токенами;
- `session.dataType`: `{ id: number, username: string, email: string, role: string }` — тип данных сессии NuxtAuth (фактический ответ `/api/users/me` также содержит `description`).

`experimental.payloadExtraction: false`, `devtools.enabled: true`, `compatibilityDate: '2026-11-06'`.

Тема Nuxt UI описана в [`frontend/app/app.config.ts`](../../frontend/app/app.config.ts): `primary: 'terracotta'`, `gray: 'navy'`; переопределены `button` (цвета `primary`, `red`, shadow/ring/focus-visible/disabled), `input`, `textarea`, `select`, `selectMenu` (кремовый фон, рамка, тень, русские подписи пустых состояний «Ничего не найдено», «Ничего не найдено по «{query}»»), `modal`, `card`. Общие утилиты полей и кнопок при этом дублируются явными классами в компонентах, потому что тема v2 не перекрывает все дефолты Nuxt UI (см. комментарий в `decks/[id].vue` и `CardEditor.vue`).

Корневой [`frontend/app/app.vue`](../../frontend/app/app.vue) — только `<NuxtLayout>` + `<NuxtPage>`.

`tailwind.config.ts` (корень `frontend/`) задаёт:

- семантические цвета как CSS-переменные: `canvas`, `surface`, `raised`, `divider`, `content`, `muted`, `link`, `focus`, `danger`, `warning`, `blue`, `magenta`, `accent`, `brand.primary`, `brand.primary-hover`;
- полные шкалы 50–950: `terracotta`, `orange`, `peach`, `sage`, `teal`, `navy`, `red`;
- шрифты: `sans: ['Golos Text', 'Onest', 'sans-serif']`, `display: ['Russo One', 'Unbounded', 'sans-serif']`;
- радиусы `control` (`var(--radius-control)` = `0.75rem`), `card` (`1.25rem`);
- тени `shadow-retro`, `shadow-retro-sm`, `shadow-retro-lg`, `shadow-retro-hover` — жёсткие смещённые тени в navy-оттенке;
- анимации `animate-fade-up` (280 ms), `animate-pop-in` (180 ms), `animate-shimmer` (1.4 s).

`frontend/tsconfig.json` — solution-style файл только со ссылками на сгенерированные `.nuxt/tsconfig.app.json`, `tsconfig.server.json`, `tsconfig.shared.json`, `tsconfig.node.json`.

## 5.3. Структура `frontend/app/`

| Каталог | Назначение | Ключевые файлы |
|---|---|---|
| `pages/` | Файловый роутинг Nuxt; все экраны приложения | `index.vue`, `cards.vue`, `decks/[id].vue`, `games/index.vue`, `games/[id].vue`, `sessions/[id].vue`, `sessions/[id]/display.vue`, `join.vue`, `auth/{login,register}.vue`, `user/profile.vue` |
| `layouts/` | Обёртки страниц | `default.vue` (следит за потерей пользователя), `auth.vue` (минимальная шапка + контент) |
| `middleware/auth/` | Навигационные guards | `auth.ts` (защищённые страницы), `01.guest.ts` (только для гостя) |
| `plugins/` | Инициализация до монтирования | `00.auth-config.ts`, `00.tuna-fetch.client.ts`, `01.auth-refresh.client.ts` |
| `components/workspace/` | Оболочка рабочего пространства | `AppHeader.vue`, `CollectionCard.vue`, `DeckCreateDialog.vue` |
| `components/lobby/` | Игровые панели и экранные виджеты | `GamePanel.vue`, `JeopardyPanel.vue`, `AuctionPanel.vue`, `RoulettePanel.vue`, `CasePanel.vue`, `CaseBox.vue`, `MarketScale.vue`, `MarketRevealVideo.vue`, `SkinReel.vue`, `RouletteWheel.vue`, `LobbyPlayers.vue`, `AutoAdvanceSettings.vue`, `AnimatedBalance.vue`, `InviteQr.vue` |
| `components/content/` | Редактор карточек, рендер контента, медиа | `EditorChrome.vue`, `DeckTitleEditor.vue`, `CardListItem.vue`, `CardEditor.vue`, `RichTextEditor.vue`, `CardTableEditor.vue`, `BlocksView.vue`, `SlashMenu.vue`, `InlineDocument.vue`, `DeckTraining.vue`, `MediaImage.vue`, `MediaUpload.vue`, `MarketVideoUpload.vue` |
| `components/ui/` | Общие UI-примитивы | `PageHeader.vue`, `StatusBadge.vue`, `EmptyState.vue`, `InlineAlert.vue`, `ConfirmInline.vue`, `NumberInput.vue`, `PlayerAvatar.vue`, `ConfettiField.vue` |
| `components/base/` | Базовые элементы | `AppIcon.vue`, `BaseInput.vue` |
| `components/brand/` | Брендинг и 3D-логотип | `BrandLogo.vue`, `Logo3D.vue` |
| `components/auth/` | Форма входа/регистрации | `AuthForm.vue` |
| `composables/api/` | HTTP-клиент | `useApi.ts` |
| `composables/auth/` | Сессия и операции входа | `useAuthSession.ts`, `useAppAuth.ts` |
| `composables/content/` | Данные рабочего пространства и черновики | `useWorkspace.ts`, `useCards.ts`, `useCardDraft.ts`, `useGameDrafts.ts`, `useOpenLobby.ts` |
| `composables/lobby/` | Лобби | `useInviteUrl.ts` |
| `utils/` | Pure-утилиты, API-эндпоинты, форматирование | `apiEndpoints.ts`, `avatars.ts`, `format.ts`, `markdown.ts`, `content/*`, `tiptap/*`, `roulette-scene/*` |
| `assets/` | Стили, шрифты, иконки, аватары, спрайт кейса | `css/main.css`, `css/fonts.css`, `fonts/`, `icons/`, `avatars/avatar-01..20.svg`, `case/skins-sprite.png` |
| `types/` | TypeScript-типы домена | `content/{card,deck,game}.ts`, `user/user.ts`, `user/auth/userAuth.ts` |
| `utils/auth/test.ts` | Пустой файл (0 строк), фактически не используется | — |

Nuxt автоимпортирует компоненты и composables, но в проекте принято явно импортировать компоненты в `<script setup>` (в том числе `components/ui/*` — иначе они резолвятся с префиксом `Ui`; это отмечено в `docs/design/frontend-redesign.md`).

## 5.4. Роутинг, layouts и страницы

Карта маршрутов (`frontend/app/pages/`):

```mermaid
flowchart TD
  Root["/ (index.vue, layout:false)"] -->|"ensureInitialized + authenticated"| Cards["/cards"]
  Root -->|"гость или ошибка проверки"| Join["/join"]
  Root --> Login["/auth/login"]
  Login -->|"guest middleware"| AuthForm["AuthForm"]
  Register["/auth/register"] --> AuthForm
  Cards --> Deck["/decks/:id"]
  Cards --> Games["/games"]
  Games --> GameEditor["/games/:id"]
  Games -->|"POST /api/events/:id/sessions"| Session["/sessions/:id (ведущий)"]
  Session -->|"вложенный маршрут"| Display["/sessions/:id/display"]
  Join -->|"player-token"| Pillar["LobbyPlayers + GamePanel"]
  Session --> GamePanel["GamePanel (host)"]
  Cards --> Profile["/user/profile"]
```

| Маршрут | Файл | Layout | Middleware | Назначение и поведение |
|---|---|---|---|---|
| `/` | [`pages/index.vue`](../../frontend/app/pages/index.vue) | `false` | нет (проверка в `onMounted`-подобном top-level `await`) | Приветственный экран: `Logo3D`, `ConfettiField`, кнопки «Присоединиться к игре» (`/join`) и «Войти в аккаунт» (`/auth/login`). Вызывает `ensureInitialized()`; при `authenticated` — `navigateTo('/cards', { replace: true })`; ошибки проверки проглатываются, чтобы игрок мог войти по коду |
| `/auth/login` | [`pages/auth/login.vue`](../../frontend/app/pages/auth/login.vue) | `auth` | `01.guest` | Минимальная шапка (`AppHeader variant="minimal"`), ссылка «Присоединиться к игре» на `/join`, `AuthForm mode="login"` |
| `/auth/register` | [`pages/auth/register.vue`](../../frontend/app/pages/auth/register.vue) | `auth` | `01.guest` | `AuthForm mode="register"` |
| `/cards` | [`pages/cards.vue`](../../frontend/app/pages/cards.vue) | `default` | `auth` | «Мои карточки»: список коллекций (`useWorkspace`), клиентский поиск по названию/описанию, счётчик с русскими формами, скелетоны 6 карточек, ошибка с «Повторить», пустое состояние, сетка `CollectionCard`, «Показать больше коллекций», `DeckCreateDialog`, тост-уведомление |
| `/decks/:id` | [`pages/decks/[id].vue`](../../frontend/app/pages/decks/%5Bid%5D.vue) | не задан → `default` | не задан | Редактор коллекции и карточек в `EditorChrome`; для `JEOPARDY` — панель категорий; карточки редактируются по одной, остальные read-only; настройки в модальном окне; тренировка/предпросмотр викторины; последние коллекции в сайдбаре из `localStorage` (`recent-decks`). Так как middleware не указан, при отсутствии сессии страница отрисует ошибку загрузки «Не удалось загрузить коллекцию.» после 401 |
| `/games` | [`pages/games/index.vue`](../../frontend/app/pages/games/index.vue) | `default` | `auth` | «Мои игры»: блок активных лобби (`GET /api/sessions/active`) с кодом, счётчиком `N/30` и ссылкой «Вернуться в лобби»; список сценариев с поиском, бейджами типов этапов, статусом «Опубликована»/«Черновик», кнопки-иконки «Играть»/«Изменить»/удаление с доступными именами и `ConfirmInline`; пагинация по 10; секция локальных legacy-черновиков; создание игры (`POST /api/events/:id` с `crypto.randomUUID` и телом `{ title: 'Новая игра', revision: 0, stages: [] }`, редирект в редактор) |
| `/games/:id` | [`pages/games/[id].vue`](../../frontend/app/pages/games/%5Bid%5D.vue) | не задан → `default` | `auth` | Конструктор игры: шапка с автосохраняемым названием, статусом сохранения, «Общие настройки», «Играть»; общие настройки (стартовый баланс, автопереход, динамический баланс); список этапов с drag-and-drop и кнопками ↑/↓; формы настроек всех шести типов; добавление этапов; перенос локального черновика (`?local=1`) |
| `/sessions/:id` | [`pages/sessions/[id].vue`](../../frontend/app/pages/sessions/%5Bid%5D.vue) | не задан → `default` | `auth` | Лобби ведущего и проведение игры. Если путь заканчивается на `/display`, рендерит только `<NuxtPage />` без элементов ведущего. Для `LOBBY`: код, QR и ссылка-приглашение (`InviteQr`, `useInviteUrl`, копирование), «Начать игру», «Закрыть лобби» с подтверждением, `LobbyPlayers` с удалением игрока; `RUNNING`: статус этапа, код, игроки, досрочное завершение сессии, `GamePanel host`, `AutoAdvanceSettings`; `CLOSED`/`EXPIRED`: сообщение и ссылка «К моим играм» |
| `/sessions/:id/display` | [`pages/sessions/[id]/display.vue`](../../frontend/app/pages/sessions/%5Bid%5D/display.vue) | `false` | `auth` | Вложенная страница общего экрана (рендерится внутри `[id].vue` через `<NuxtPage v-if="isDisplay" />`). Только просмотр, без управляющих кнопок (см. 5.7) |
| `/join` | [`pages/join.vue`](../../frontend/app/pages/join.vue) | `false` | нет | Вход игрока по шестизначному коду: проверка профиля (`ensureInitialized`), поле кода (leading zeros сохраняются, `maxlength=6`), имя для гостя, выбор одного из 20 аватаров с сохранением в `localStorage`, идемпотентная отправка входа (`X-Join-Request-Id`/`X-Join-Request-Secret`), восстановление сессии из `sessionStorage`/`localStorage`, опрос лобби, `LobbyPlayers`/`GamePanel` с player-token |
| `/user/profile` | [`pages/user/profile.vue`](../../frontend/app/pages/user/profile.vue) | не задан → `default` | `auth` | Профиль: загрузка `GET /api/users/me`, поля имени, описания (счётчик `N / 2000`), почты, нового и текущего пароля; клиентская проверка обязательности текущего пароля при смене почты/пароля; успех/ошибка; после сохранения перезагружает сессию `auth.getSession()` |

Детали навигации и оболочек:

- [`frontend/app/layouts/default.vue`](../../frontend/app/layouts/default.vue) — только контейнер `min-h-dvh bg-canvas font-sans text-content` и watcher по `user`: если пользователь был и стал пустым, выполняется переход `/auth/login?expired=1` (replace). `AuthForm` при `expired=1` показывает предупреждение «Сессия истекла. Войдите снова, чтобы продолжить работу.».
- [`frontend/app/layouts/auth.vue`](../../frontend/app/layouts/auth.vue) — `AppHeader variant="minimal"` (только логотип) + слот.
- [`frontend/app/components/workspace/AppHeader.vue`](../../frontend/app/components/workspace/AppHeader.vue) — липкая шапка (`sticky top-0 z-40`): логотип `BrandLogo`, две вкладки «Мои карточки» (`/cards`, активна также на `/decks/*`) и «Мои игры» (`/games`, активна также на `/sessions/*`) с `aria-current="page"`, меню пользователя (`role="menu"`, инициалы, имя, email, «Настройки профиля», «Выйти»). Закрывается по клику вне и Escape. На `sessions/[id]` используется `hide-collections` (проп объявлен, но в текущем шаблоне `AppHeader` не используется — вкладки показываются всегда).
- `useInviteUrl` ([`composables/lobby/useInviteUrl.ts`](../../frontend/app/composables/lobby/useInviteUrl.ts)) строит ссылку приглашения от `window.location.origin` + `config.app.baseURL` + `join`, добавляя query `code` и `inviteId`. Одна и та же ссылка используется в лобби ведущего и на общем экране; так как `baseURL` — `/67-cards/`, получается `<origin>/67-cards/join?code=...&inviteId=...`.

## 5.5. Слой API

### 5.5.1. Реестр эндпоинтов

Все пути и методы централизованы в [`frontend/app/utils/apiEndpoints.ts`](../../frontend/app/utils/apiEndpoints.ts). Каждый эндпоинт — `EndpointConfig<Req, Res>` с полями `path`, `method` и фантомными `_req`/`_res` для вывода типов (физически в JS их нет). Вызов в коде всегда выглядит как `useApi().request(apiEndpoints.xxx.yyy, { body?, headers?, query? })`; отдельные `$fetch`-обёртки для API не создаются.

Группы эндпоинтов:

| Группа | Методы |
|---|---|
| `auth` | `login`, `register`, `refresh`, `logout` |
| `users` | `me` (`GET /api/users/me`), `update` (`PATCH /api/users/me`) |
| `decks` | `list`, `create`, `get`, `update` (`PATCH /api/decks/:id/title`), `gameMode` (`PATCH /api/decks/:id/game-mode`) |
| `categories(deckId)` | `list`, `create`, `rename`, `reorder`, `delete` |
| `cards(deckId)` | `list`, `create`, `createBatch`, `get`, `update`, `delete` |
| `events` | `list`, `create`-подобный `save(id)` (`PUT /api/events/:id`), `get`, `delete`, `publish` |
| `sessions` (ведущий) | `open(eventId)`, `get`, `active`, `join`, `close`, `kick`, `autoAdvance`/`setAutoAdvance`, `game`, `jeopardy`, `jeopardySelect`, `jeopardyCloseVote`, `jeopardyJudge`, `displayJeopardy`, `adjustments`, `adjust`, `start`, `next`, `closeRound`, `resolve`, `revealPreset`, `startMarketVideo`, `finishMarketVideo`, `skipMarketVideo`, `auction`, `auctionClose`, `roulette`, `case`, `caseSpin` |
| `lobby` (игрок, гостевой контур) | `join`, `get`, `leave`, `game`, `answer`, `bet`, `jeopardy`, `jeopardySelect`, `jeopardyReady`, `jeopardyAnswer`, `auction`, `auctionBid`, `roulette`, `rouletteBet`, `case` |

В этом же файле объявлены доменные типы экранов: `GameView`, `JeopardyView`, `AuctionView`, `RouletteView`, `CaseView`, `ScoreAdjustment`, `MarketStats`, `LeaderDraw`, `LobbySession`, `HostLobbySession`, `ActiveLobby`, `JoinLobbyResponse`, `DeckCategory` и др. HTTP-контракт общего игрового снимка — вложенный `PlayViewResponse` в `utils/normalizeGameView.ts`: `useApi.request` преобразует его в `GameView` только на маршрутах с `gameView: true`, включая ответы команд. Отдельные состояния аукциона, рулетки, кейса и «Своей игры» не преобразуются.

### 5.5.2. `useApi`

[`frontend/app/composables/api/useApi.ts`](../../frontend/app/composables/api/useApi.ts) создаёт на каждый вызов `$fetch.create({ baseURL: config.public.apiBase, credentials: 'omit' })`. Cookies к API не отправляются: аутентификация ведущего — Bearer access-токен в `Authorization`, игрока — отдельный `X-Player-Token` в заголовках конкретного запроса.

Классификация запроса:

- `isAuthEndpoint` — путь начинается с `/api/auth/` (логин, регистрация, refresh, logout);
- `isGuestEndpoint` — путь начинается с `/api/lobby/` (игровые запросы игрока);
- `usesSession = !isAuthEndpoint && !isGuestEndpoint` — пользовательская сессия нужна для всех остальных путей (коллекции, карточки, события, ведущийские `sessions`).

Порядок выполнения:

```mermaid
sequenceDiagram
  participant C as Компонент / composable
  participant A as useApi.request
  participant S as useAuthSession
  participant F as $fetch (baseURL=apiBase)
  C->>A: endpoint, options
  alt usesSession и shouldRefresh()
    A->>S: refreshSession() (single-flight)
  end
  A->>A: buildHeaders: удалить Authorization; если usesSession и есть token — установить
  A->>F: endpoint.path, method, options, headers
  F-->>A: ответ
  alt 401 и usesSession
    A->>S: refreshSession()
    alt refresh успешен
      A->>F: повтор исходного запроса с новым токеном
      F-->>A: ответ / снова 401 (тогда clearSession)
    else refresh неуспешен
      A->>S: clearSession()
    end
  end
  A-->>C: ответ или ошибка
```

Особенности:

- `credentials: 'omit'` действует для всех запросов через `useApi`, включая auth-эндпоинты.
- `buildHeaders()` всегда удаляет переданный вызывающим кодом `Authorization` (защита от подстановки чужого/устаревшего токена), но сохраняет остальные заголовки, включая `X-Player-Token` и `X-Join-Request-*`.
- Проактивное обновление выполняется до запроса, если `shouldRefresh()` (см. 5.6) и включена сессия; при неудаче и отсутствии access-токена сессия очищается.
- Реакция на 401: один раз пробует `refreshSession()`; если refresh удался — повторяет исходный запрос (включая неидемпотентные `POST`/`PUT`, поэтому идемпотентность команд на бэкенде обеспечивается ключами команд/идентификаторами); если повтор снова 401 — `clearSession()` и проброс ошибки.
- Если `usesSession === false`, ни токен, ни refresh не используются и 401 не перехватывается.

### 5.5.3. Запросы вне `useApi`

Для бинарных медиа и загрузок `useApi` не используется: вручную вызывается `fetch(`${config.public.apiBase}${path}`, ...)` с токеном из `session.ensureFreshToken()` (или с `X-Player-Token`), потому что нужен `FormData`, `Response.blob()` и контроль над abort/blob URL. Это места:

| Компонент | Запрос | Особенности |
|---|---|---|
| [`MediaImage.vue`](../../frontend/app/components/content/MediaImage.vue) | `GET <apiBase><path>` | Заголовок `X-Player-Token`, если передан `playerToken`, иначе `Authorization` через `ensureFreshToken()`. Ответ → `Blob` → `URL.createObjectURL`; при ошибке — «Не удалось загрузить изображение», при загрузке — «Загрузка изображения…». Старый blob URL отзывается; показанный blob URL отзывается при размонтировании |
| [`MediaUpload.vue`](../../frontend/app/components/content/MediaUpload.vue) | `POST <apiBase><path>` (multipart, поле `file`) | Проверка на клиенте: JPEG/PNG, до 10 МБ. Возвращает `id` через `update:imageId`; превью — `MediaImage` по `<path>/<imageId>`; удаление — `update:imageId(null)` |
| [`MarketVideoUpload.vue`](../../frontend/app/components/content/MarketVideoUpload.vue) | `POST <apiBase>/api/events/:eventId/market-videos` | MP4, до 50 МБ; подсказка про H.264 и 5 минут; возвращает `videoId` |
| [`MarketRevealVideo.vue`](../../frontend/app/components/lobby/MarketRevealVideo.vue) | `GET <apiBase>/api/sessions/:sessionId/game/market/videos/:videoId` | Токен через `ensureFreshToken()`, `AbortController`, blob URL; `<video controls playsinline>`, по `ended` вызывает `POST .../market/video/finished`; при ошибке — повторы загрузки/раскрытия |
| [`pages/join.vue`](../../frontend/app/pages/join.vue) | через `useApi` с `X-Player-Token` и `X-Join-Request-*` | Несмотря на использование `useApi`, это гостевые `/api/lobby/*` или `/api/sessions/join` с собственными заголовками |

CSP в `nuxt.config.ts` разрешает `img-src 'self' data: blob:` и `media-src 'self' blob:` — как раз под blob URL.

### 5.5.4. `useApi` и NuxtAuth

`useAuth()` (из `@sidebase/nuxt-auth`) отвечает только за хранение пары токенов и профиля (`token`, `refreshToken`, `data`, `status`, `signIn`, `signUp`, `signOut`, `refresh`, `getSession`). Все прикладные запросы идут через `useApi`. При этом у `useApi` и NuxtAuth общий `runtimeConfig.public.apiBase` (NuxtAuth получает его в `auth.baseURL` в плагине `00.auth-config.ts`), поэтому оба контура бьют в один backend.

## 5.6. Аутентификация на фронтенде

### 5.6.1. Плагин `00.auth-config.ts`

[`frontend/app/plugins/00.auth-config.ts`](../../frontend/app/plugins/00.auth-config.ts) (`enforce: 'pre'`):

1. Если `config.public.apiBase` пуст и код выполняется на клиенте — устанавливает `config.public.apiBase = window.location.origin`. Это нужно, потому что глобальный `$fetch` Nuxt добавляет `app.baseURL` (`/67-cards/`) к относительному пути, и запрос ушёл бы на `/67-cards/api/...` вместо проксируемого `/api/...` (подробнее в 5.7).
2. Присваивает `config.public.auth.baseURL = config.public.apiBase` — NuxtAuth получает адрес API во время выполнения, а не при сборке.
3. Для `provider.type === 'local'` задаёт имена cookie: `provider.token.cookieName = '67cards.token'`, `provider.refresh.token.cookieName = '67cards.refresh'`.
4. Вычисляет `secure = import.meta.client && location.protocol === 'https:'` и выставляет `secureCookieAttribute` для access- и refresh-cookie. На HTTP (локальный `http://127.0.0.1:3000`) cookie не secure, на HTTPS (Tuna, production) — secure.

### 5.6.2. Cookie и токены

| Cookie | Содержимое | Срок (конфиг) | Атрибуты |
|---|---|---|---|
| `67cards.token` | access-JWT (Bearer) | 900 с (`maxAgeInSeconds: 900`) | `SameSite=Lax`, `Secure` на HTTPS |
| `67cards.refresh` | ротируемый refresh-токен | 30 дней (`60 * 60 * 24 * 30`) | `SameSite=Lax`, `Secure` на HTTPS |

Access-токен — JWT; клиент декодирует payload (`exp`) функцией `tokenExpiresAt` без проверки подписи. Refresh-токен ротируемый: каждый `POST /api/auth/refresh` возвращает новую пару, а повторное использование старого refresh-токена на сервере трактуется как компрометация. Поэтому все обновления на клиенте сериализованы single-flight (см. ниже).

### 5.6.3. `useAuthSession`

[`frontend/app/composables/auth/useAuthSession.ts`](../../frontend/app/composables/auth/useAuthSession.ts):

- `tokenExpiresAt(token)` — декодирует base64url-payload JWT и возвращает `exp * 1000` или `null`.
- `shouldRefresh(bufferMs = 2 * 60 * 1000)`: `false`, если нет `refreshToken`; `true`, если нет access-токена (но есть refresh); иначе `exp - Date.now() <= bufferMs`. Если `exp` не разобрать (`null`), возвращает `false` — обновление тогда произойдёт по 401 или по таймеру по умолчанию.
- `refreshSession()` — модульная переменная `refreshPromise` на уровне файла: параллельные вызовы из любого компонента получают один и тот же промис; внутри вызывается `auth.refresh()`, результат `Boolean(auth.token.value && auth.data.value)`, ошибки проглатываются в `false`.
- `clearSession()` — `auth.signOut({ redirect: false })` с подавлением ошибок.
- `ensureFreshToken()` — при `shouldRefresh()` вызывает `refreshSession()`, при неудаче и отсутствии токена очищает сессию, возвращает `auth.token.value` (используется для ручных `fetch` медиа).

### 5.6.4. `useAppAuth` и форма

[`frontend/app/composables/auth/useAppAuth.ts`](../../frontend/app/composables/auth/useAppAuth.ts):

- `login(data)` — `auth.signIn(data, { redirect: false })`; если после этого `status !== 'authenticated'`, бросает `SessionConfirmationError('Не удалось получить данные пользователя после входа. Попробуйте ещё раз.')`. Форма отправляет имя пользователя или почту в существующем поле `email`. API также принимает `username` вместо `email`. Для регистрации обязательны оба поля и пароль.
- `register(data)` — `auth.signUp(data, { preventLoginFlow: true, redirect: false })` (регистрация не выполняет вход автоматически).
- `logout()` — `auth.signOut({ redirect: false })`.
- `ensureInitialized()`:
  - если `auth.data` уже есть — при `shouldRefresh()` обновляет сессию и выходит;
  - иначе если `shouldRefresh()` (например, access-cookie истёк после закрытия вкладки, а refresh-cookie осталась) — пытается `refreshSession()`; при успехе выходит;
  - если refresh не удался и access-токена нет — выходит;
  - если access-токен есть — вызывает `auth.getSession()` (`GET /api/users/me`).

`AuthForm.vue` ([`components/auth/AuthForm.vue`](../../frontend/app/components/auth/AuthForm.vue)) для регистрации сначала вызывает `register`, запоминает `registered = true`, показывает «Аккаунт создан. Выполняем вход…» и затем вызывает `login`. При ошибке на этапе входа повторная отправка не регистрирует пользователя заново (поля блокируются `readonly`, кнопка меняется на «Войти»). После успеха — `navigateTo('/', { replace: true })`. Извлечение текста ошибки поддерживает `SessionConfirmationError`, строку, `{ data: { message } }`, `{ statusMessage }`, `{ message }`. Блок «Другие способы входа» (MAX, VK, Mail) — неактивные кнопки-заглушки (`disabled`, title «— недоступно»).

### 5.6.5. Middleware и редиректы

- [`middleware/auth/auth.ts`](../../frontend/app/middleware/auth/auth.ts): вызывает `ensureInitialized()`; при исключении бросает `createError({ statusCode: 503 })`; если `status === 'unauthenticated'` — `navigateTo('/auth/login')`.
- [`middleware/auth/01.guest.ts`](../../frontend/app/middleware/auth/01.guest.ts): та же инициализация (ошибка → 503 с `console.error`), но при `status === 'authenticated'` — `navigateTo('/')`.
- Middleware подключаются явным импортом в `definePageMeta` (`middleware: auth` / `middleware: guest`).
- `layouts/default.vue` дублирует реакцию на потерю пользователя: при переходе `user` из значения в `null` — редирект на `/auth/login?expired=1`.
- `AppHeader.signOut()` и `EditorChrome` → `logout()`, затем `navigateTo('/auth/login', { replace: true })`.

### 5.6.6. Планировщик обновления `01.auth-refresh.client.ts`

[`frontend/app/plugins/01.auth-refresh.client.ts`](../../frontend/app/plugins/01.auth-refresh.client.ts) (только клиент):

- `schedule()`: если есть `refreshToken`, вычисляет задержку `exp - Date.now() - 120_000`, зажимает в `[5_000, 2_147_000_000]` мс; если `exp` неизвестен — 60 000 мс; если access-токена нет — 5 000 мс. Таймер вызывает `refreshIfNeeded()`, который при `shouldRefresh(120_000)` делает `refreshSession()` и при неудаче `clearSession()`, затем перепланирует.
- Watch на `auth.token`, `auth.refreshToken`, `auth.status` пересчитывает таймер (в том числе при логине/логауте).
- При возврате на вкладку (`visibilitychange` → `visible`) и `window.focus` вызывает `refreshIfNeeded(5 * 60 * 1000)` — обновляет, если до истечения меньше 5 минут (покрывает долгий сон вкладки).
- На `pagehide` очищает таймер и слушатели; на `app:mounted` планирует повторно.
- Встроенный планировщик NuxtAuth отключён в `nuxt.config.ts`, чтобы не было гонок и лишних обновлений при фокусе окна.

## 5.7. Прокси Nuxt, Tuna и `NUXT_PUBLIC_API_BASE`

### 5.7.1. Зачем нужен прокси

В `nuxt.config.ts` задано `routeRules: { '/api/**': { proxy: 'http://127.0.0.1:16768/api/**' } }`. Nuxt dev-сервер на `127.0.0.1:3000` принимает и статику, и `/api/**`, проксируя последние на локальный backend (`spring-app`, снаружи `127.0.0.1:16768`). Это позволяет открывать приложение через один туннель Tuna, пробрасывающий только порт 3000, и не настраивать CORS для локальной разработки.

Пустое `apiBase` трактуется как «API на том же origin». Однако Nuxt добавляет `app.baseURL` (`/67-cards/`) к относительным путям глобального `$fetch`, поэтому запрос к `/api/...` ушёл бы на `/67-cards/api/...`. Плагин `00.auth-config.ts` устраняет это, подставляя на клиенте абсолютный `window.location.origin` (например, `http://127.0.0.1:3000` или `https://<туннель>.a.2na.am`). После этого `$fetch.create({ baseURL })` формирует `<origin>/api/...`, а `routeRules` проксирует запрос на backend.

### 5.7.2. Заголовок Tuna

Tuna при первом открытии домена в браузере может отвечать HTML-заглушкой «Требуется подтверждение» на обычные запросы, включая `fetch` к `/api`. [`frontend/app/plugins/00.tuna-fetch.client.ts`](../../frontend/app/plugins/00.tuna-fetch.client.ts) (`enforce: 'pre'`) оборачивает `window.fetch`: если URL same-origin и путь начинается с `/api/` или `/67-cards/api/`, в заголовки добавляется `tuna-skip-browser-warning: 1`. Для остальных запросов (включая внешний API на другом origin) заголовок не добавляется, чтобы не ломать CORS. Оборачивается именно `window.fetch`, поэтому заголовок получают и `$fetch` (OFetch использует `fetch`), и ручные `fetch` для медиа.

### 5.7.3. Режимы запуска

| Режим | `apiBase` | Как ходят запросы | Что настроить |
|---|---|---|---|
| Локальный `npm run dev` | `''` → `window.location.origin` | `<origin>/api/...` → routeRules → `http://127.0.0.1:16768/api/**` | Запущены backend (Docker Compose) и Nuxt; `devServer.host = 127.0.0.1` |
| Через Tuna | `''` → `window.location.origin` туннеля | `<https://туннель>/api/...` → routeRules → backend | Хост туннеля в `vite.server.allowedHosts` (`.2na.am`), origin туннеля в `CORS_ALLOWED_ORIGINS` backend (если запросы идут в обход прокси или проверяется origin), `tuna-skip-browser-warning: 1` |
| Внешний/отдельный backend (прод-статика) | `NUXT_PUBLIC_API_BASE`, например `https://backend-ssnagin.ssngn.ru/67-cards` | Браузер напрямую на этот origin; префикс `/api/...` эндпоинтов добавляется к `apiBase` | CORS на backend (`CORS_ALLOWED_ORIGINS`); заголовок Tuna не добавляется, т.к. origin другой |
| Пустая переменная на статике | `''` → `window.location.origin` | `<origin>/api/...` на том же домене, где лежит статика | Нужен reverse proxy, проксирующий `/api/**` на backend |

Пример с внешним адресом документирован в [`frontend/.env.example`](../../frontend/.env.example): `NUXT_PUBLIC_API_BASE=https://api.example.com`. В production workflow фронтенда задаются `NUXT_APP_BASE_URL=/67-cards/` и `NUXT_PUBLIC_API_BASE=https://backend-ssnagin.ssngn.ru/67-cards` (см. [`07-deployment-and-ops.md`](./07-deployment-and-ops.md)).

Медиа-URL в коде строятся как `${config.public.apiBase}/api/sessions/...`, `${config.public.apiBase}/api/lobby/...`, `${config.public.apiBase}/api/decks/...` — то есть `apiBase` не должен заканчиваться на `/api`, а должен быть origin (или base-путём перед `/api`), как в примере `https://backend-ssnagin.ssngn.ru/67-cards`.

## 5.8. Игровые панели и лобби

Страница ведущего и страница игрока используют один набор компонентов `components/lobby/`. Модель состояний: сервер отдаёт вложенный `PlayViewResponse` (общие данные и `round.stage` текущего режима); клиентский адаптер `normalizeGameView` предоставляет экранам `GameView` (вопрос, варианты, фаза `PREPARING`/`OPEN`/`AWAIT_RESULT`/`RESULT`, дедлайны `opensAt`/`deadline`, `serverNow`, балансы и т.д.). Клиент синхронизирует часы по `serverNow` (`offset = Date.parse(serverNow) - Date.now()`) и опрашивает сервер. Результаты случайных механик (рулетка, кейс, кубик) всегда определены сервером; клиентская анимация лишь откладывает их показ.

### 5.8.1. Опрос и синхронизация

| Экран/компонент | Интервал | Источник | Примечания |
|---|---|---|---|
| `pages/sessions/[id].vue` (ведущий) | 1000 мс в `RUNNING`/`FINISHED`, иначе 3000 мс; останов после `CLOSED` | `sessions.get` + `sessions.game` | В `RUNNING`/`FINISHED` пропускает `sessions.get` и берёт статус из `game`; защита от гонок через `generation`; при ошибке показывает стейл-предупреждение и продолжает опрос |
| `pages/join.vue` (игрок) | 1000 мс в `RUNNING`, иначе 3000 мс; при `RUNNING` `lobby.get` пропускается | `lobby.get` + `lobby.game` | Восстановление сессии: `attempt` в `sessionStorage` до запроса, комнаты в `localStorage` (`67cards:lobby:rooms`) для повторного входа; `CLOSED`/`KICKED`/401/410 — `expired` |
| `GamePanel.vue` | нет своего опроса; получает `game` пропсом | `props.game` | Есть ускоренный добор в начале раунда: при `PREPARING` и истечении `countdown` шлёт `game` каждые 150 мс (до 1000 мс при ошибке), чтобы не пропустить `OPEN`; часы `setInterval` 50 мс |
| `JeopardyPanel.vue` | 2000 мс | `sessions.jeopardy` (host) / `lobby.jeopardy` (player) | При смене `roundId`/`phase`/респондента подтягивает `game` и эмитит `updated`; локальный `state` обновляет фазу сразу после команды, затем фоновая сверка |
| `AuctionPanel.vue` | 1000 мс + локальный тикер 250 мс | `sessions.auction` / `lobby.auction` | По истечении таймера/окна `PREPARING` запрашивает refresh не чаще раза в 500 мс; команда ставки несёт `commandId` |
| `RoulettePanel.vue` | 1000 мс + часы 500 мс | `sessions.roulette` / `lobby.roulette` | После `RESULT` показ итога через 5.8 с (или сразу при `prefers-reduced-motion`), затем эмит `revealed` в `GamePanel` |
| `CasePanel.vue` | 1000 мс + часы 250 мс | `sessions.case` / `lobby.case` | После `RESULT` показ результатов через `CASE_REEL_DURATION_MS` (4200 мс) или сразу при `prefers-reduced-motion`; эмит `revealed` |
| `pages/sessions/[id]/display.vue` | 1000 мс; часы 250 мс | последовательный `refresh()`: `sessions.get` → `sessions.game` → при необходимости `displayJeopardy`/`auction`/`roulette`/`case` | Последовательные запросы без параллелизма; расчёт `offset` по `serverNow` |

### 5.8.2. `GamePanel.vue`

`GamePanel` координирует команды раунда и общую блокировку на время запроса. Шаблоны одиночного ответа, формы ставки и управления исходом рынка вынесены в `QuizAnswerButton`, `MarketBetForm` и `MarketOutcomeControls`. `ScoreAdjustments` ведёт форму, повтор команды и журнал корректировок ведущего.

[`components/lobby/GamePanel.vue`](../../frontend/app/components/lobby/GamePanel.vue) — центральная панель игрового раунда. Пропсы: `sessionId`, `game: GameView`, `host?`, `token?` (player-token), `disconnected?`; эмит `updated(game)`. Используется:

- на странице ведущего: `<GamePanel ... host @updated="updateGame" />`;
- на странице игрока: `<GamePanel ... :token="token" :disconnected="!!error" @updated="updateGame" />`.

Что отображает и делает:

- **Баннеры**: потеря связи (`disconnected`) и локальная ошибка действия (`error`).
- **Бросок кубика лидера**: если `game.leaderDraw && !revealPending` — карточка с гранью, аватаром, именем, `face из sides` и строкой про баланс (`applied` → «Баланс уменьшен: before → after», иначе «Баланс не изменился: after»).
- **Выбор специализированной панели** по `game.type` (при наличии `roundId` и `status !== 'FINISHED'`): `CASE` → `CasePanel`, `ROULETTE` → `RoulettePanel`, `AUCTION` → `AuctionPanel`, `JEOPARDY` → `JeopardyPanel`.
- **Финал** (`status === 'FINISHED'`): «Игра завершена», аватары и имена всех игроков с максимальным балансом (`Победители: ...`).
- **Викторина и рынок (общая ветка)** для `QUIZ`/`MARKET`:
  - заголовок этапа и бейдж фазы: `PREPARING` → «Отсчёт», `OPEN` → «Идёт раунд», `AWAIT_RESULT` → «Ожидание ведущего», иначе «Результат»;
  - в `PREPARING` вопрос скрыт (до окончания отсчёта), показывается «Приготовьтесь: начало через N сек.»;
  - вопрос: для `QUIZ` — `BlocksView` (richText/legacy), для `MARKET` — текст `game.question`; изображение `MediaImage` (host — `/api/sessions/:id/game/images/:imageId`, игрок — `/api/lobby/:id/game/images/:imageId` с `player-token`);
  - таймер `OPEN`: «До закрытия: примерно N сек.»;
  - `AWAIT_RESULT`: «Ставки закрыты. Видео показывается на экране презентации.» или «…Ожидаем решение ведущего.»;
  - для `MARKET` игроку показывается доступный баланс; `MarketScale` выводится при наличии `marketStats`;
  - **варианты ответа**: каждая строка — это либо `<button>` на всю ширину (режим одиночного выбора квиза игрока), либо `<div>`. В режиме одиночного выбора (`QUIZ`, игрок, `answerRule !== 'ALL'`, фаза `OPEN`/`PREPARING`) клик по всей карточке варианта отправляет ответ (`lobby.answer` с `{ roundId, option }`); на время отправки показывается бейдж «Отправляем…», после принятия — «Ответ принят ✓», при `chosenOption !== null` карточки блокируются. В режиме `ALL` показывается `UCheckbox` у каждого варианта и отдельная кнопка «Ответить» (отправляет `options: selectedAnswers`);
  - в `RESULT` у квиза подсвечивается правильный вариант (`correctOptions`/`correctOption`) с «✓ Верный исход», выбранный неверный — «✕ Ваш ответ»;
  - **рынок**: игрок в фазе `OPEN`/`PREPARING` видит форму ставки по каждому исходу с `NumberInput` (диапазон `0..marketMaxBet(position)`, где максимум = `availableBalance + уже поставленная ставка на этот исход`), кнопкой «Поставить», подсказкой «Принято: … · минимум minBet · максимум …». При `!allowChange` и уже сделанной ставке поле и кнопка блокируются. Ставка отправляется `lobby.bet` с `{ roundId, outcome, amount, expectedRevision }` (ревизия `betRevisionA`/`betRevisionB` — оптимистическая защита);
  - ведущему в `AWAIT_RESULT` при отсутствии preset-исхода — кнопка «Выбрать исход» с подтверждением «Зафиксировать исход «…»? Расчёт изменить нельзя.» (`sessions.resolve`);
  - при заданном заранее исходе без видео — кнопка «Раскрыть заданный исход» с подтверждением (`sessions.revealPreset`);
  - при наличии видео — «Показать видео на презентации» (`sessions.startMarketVideo`), после запуска — статус «Видео запущено…», а также «Раскрыть исход без видео» с двойным подтверждением (`sessions.skipMarketVideo`);
  - ведущему в `OPEN` — «Завершить вопрос» / «Закрыть приём ставок» с подтверждением (`sessions.closeRound`); в `RESULT` — «Далее» (`sessions.next`).
- **Результат раунда** для квиза/рынка (`RESULT`): «Ответ раскрыт» / «Исход определён», `MarketScale`, строка с правильным ответом/исходом, для игрока-квиза — «Вы ответили верно/неверно» или «Вы не ответили», изображение ответа, для ведущего — «Далее».
- **Ожидание раскрытия рулетки/кейса**: пока `revealPending` (фаза `RESULT`, но `RoulettePanel`/`CasePanel` ещё не эмитнули `revealed`), рейтинг и бросок лидера не показываются/не обновляются: `visibleScores` сортируются по «старому» балансу (`balance - change`), подпись «Итоги и изменения баллов появятся после остановки рулетки.», без изменений и анимации.
- **Панель ведущего «Далее»** для `AUCTION`/`ROULETTE`/`CASE` в `RESULT` (когда `!revealPending`).
- **Корректировка баллов** (только `host`): раскрывающийся блок с формой (игрок, изменение ±, причина), предпросмотром и подтверждением; `commandId` и `pendingAdjustment` сохраняются в `sessionStorage` (`67cards:pending-adjustment:<sessionId>`), чтобы после перезагрузки/сетевой ошибки повторить ту же команду; при 409/4xx — команда сбрасывается, при 5xx/сетевой ошибке — сохраняется для повтора. Журнал корректировок грузится при раскрытии `<details>` (событие `toggle`).
- **Рейтинг**: показывается в `RESULT` и `FINISHED`, сортировка/места по `scoreBalance` (с учётом `revealPending`), аватары, имена (при дублях имён добавляется `id.slice(0, 8)`), `AnimatedBalance` и `change` в фазе `RESULT`.
- **Подтверждения**: все необратимые действия (закрытие раунда, фиксация исхода, пропуск видео, корректировка) выполняются только после явного подтверждения в интерфейсе.

### 5.8.3. `JeopardyPanel.vue`

[`components/lobby/JeopardyPanel.vue`](../../frontend/app/components/lobby/JeopardyPanel.vue):

- Собственный локальный снимок `JeopardyView` (`state`) с опросом раз в 2 с. `matchingGame` допускает отставание снимка поля (`PREPARING`), пока `game` уже `OPEN`/`AWAIT_RESULT`/`RESULT`, чтобы вопрос не мигал пустым.
- **Поле (`BOARD`)**: `boardRows`/`boardQuestion` из `utils/content/jeopardy-board.mjs` выравнивают строки по стоимостям, поддерживая несколько вопросов одной стоимости в категории. Сетка с липким первым столбцом, горизонтальной прокруткой (`tabindex="0"`, `aria-label`), кнопки вопросов с `aria-label` («Категория, N баллов, сыграно») и текстом `?`/`✓ Сыграно`; сыгранные и пустые ячейки заблокированы/пунктирные (`aria-label="Вопрос отсутствует"`).
- **Режимы выбора вопроса**: `HOST` — выбирает ведущий; `VOTE` — игроки голосуют (`lobby.jeopardySelect`), ведущий видит счётчик «Голосов: votes / voters» и кнопку «Завершить голосование» (`sessions.jeopardyCloseVote`); `ROUND_ROBIN` — по очереди, показывается `selectorName` или «Ваша очередь выбрать вопрос».
- **Вопрос / готовность**: игрок в фазе `OPEN` нажимает большую кнопку «Готов!» (`lobby.jeopardyReady`), после успеха видит позицию в очереди; ведущий видит кнопку «Закрыть приём готовности» с подтверждением (`sessions.closeRound`).
- **Оценка**: для ручного режима (`answerMode === 'MANUAL'`) или когда никто не нажал «Готов», ведущий выбирает «Ответ верный» / «Ответ неверный» (или «Завершить вопрос»), затем подтверждает (`sessions.jeopardyJudge` с `correct` и `respondentId`). В `RESULT` — итоговая плашка и для ведущего «Далее» (`sessions.next`); ответ (`state.answer`) показывается ведущему и в `RESULT`.
- После каждой команды эмитится `updated(game)` и запускается фоновая сверка; кнопки блокируются на `busy`/`disconnected`.

### 5.8.4. `AuctionPanel.vue`

[`components/lobby/AuctionPanel.vue`](../../frontend/app/components/lobby/AuctionPanel.vue):

- Лот: название, описание, награда/эффект, изображение (`host` — `/api/sessions/...`, игрок — `/api/lobby/...` с `player-token`), начальная цена, текущая ставка, лидер с аватаром.
- Фазы: `PREPARING` — отсчёт до открытия; `OPEN` — «Торги»; `RESULT` — «Итог лота» с победителем, оплаченной суммой, наградой, для игрока — «Вы победили» / «Ваша ставка не победила» / «Ставок не было — лот пропущен».
- **Игрок** (`!host`): бейджи баланса, минимума и своей ставки; статусы «Вы лидируете» / «Вашу ставку перебили. Следующая минимальная — N»; форма суммы с `NumberInput` (min = `minimumBid`, max = баланс), кнопка «Минимум», валидация `amountError` (целое, ≥ минимума, ≤ баланса), кнопка «Сделать ставку» / «Повторить ставку».
- **Надёжность ставки**: `attempt = { roundId, commandId, amount }` хранится в `sessionStorage` (`67cards:pending-auction-bid:<sessionId>`). При сетевой ошибке или 5xx команда сохраняется и повторяется с тем же `commandId` (кнопка «Повторить ставку»); при 4xx команда сбрасывается; при изменении суммы создаётся новая команда с уведомлением. После успеха, если `myBid >= amount`, черновик очищается и показывается «Ставка принята.». При загрузке страницы сохранённая команда сверяется с `myBid` (если сервер уже принял — «Ставка уже принята.»).
- **Ведущий**: список принятых ставок (до 8rem высоты с прокруткой), кнопка «Завершить торги» с подтверждением, в котором указаны победитель и сумма к списанию либо пропуск лота (`sessions.auctionClose`).
- Доступность: `amountError` связан с полем через `described-by`, `role="alert"`, группы подтверждения размечены `<div role="group" aria-label=...>`.

### 5.8.5. `RoulettePanel.vue`, `RouletteWheel.vue`

[`RoulettePanel.vue`](../../frontend/app/components/lobby/RoulettePanel.vue):

- Опрос 1 с; часы 500 мс; `deadline` и `minBet`/`availableBalance` с сервера.
- Показ итога: `resultRevealed` становится `true` через 5.8 с после появления `state.result` (или сразу при `prefers-reduced-motion`), эмитится `revealed` в `GamePanel`. До этого — «Колесо вращается…».
- **Игрок** в фазе `OPEN`: сетка чисел 0–36 (6 колонок, кнопки ≥ 44 px, выбранное число выделено рамкой и `aria-pressed`), кнопки типов ставок «Красное», «Чёрное», «Чётное», «Нечётное» (с `aria-pressed`), поле суммы (`NumberInput`, min `minBet`, max `availableBalance`), кнопка «Поставить»/«Повторить отправку».
- **Надёжность ставки**: `Bet = { roundId, commandId, kind, number, amount }` в `sessionStorage` (`67cards:roulette:pending:<sessionId>`). При явной ошибке 4xx (кроме 408 и 429) черновик сбрасывается; при сетевой/5xx/408/429 сохраняется и повторяется с тем же `commandId`. Если ставка была отправлена, а фаза уже не `OPEN`, показывается блок «Проверим, была ли принята последняя ставка» с кнопкой проверки.
- **Ведущий**: кнопка «Завершить приём ставок» с подтверждением (`sessions.closeRound`).
- После раскрытия игроку показывается изменение (`+N баллов · баланс M`) и список принятых ставок в текстовом виде. В `RESULT` с бейджем «Результат» и подписью «Выпало: N · зеро/красное/чёрное» (зеро и цвета рассчитаны по европейскому колесу).

[`RouletteWheel.vue`](../../frontend/app/components/lobby/RouletteWheel.vue):

- 3D-сцена на Three.js (вендорный код в `utils/roulette-scene/roulette.js`, `studio.js` и `vendor/three.module.min.js`, исключён из ESLint) загружается динамическим `import()` только на клиенте; рендерер `WebGLRenderer` на `webgl2`-контексте, `ResizeObserver` подгоняет размер и `pixelRatio` (не выше 1.65 и ограничение по площади), камера адаптируется под пропорции.
- Пропс `result: number | null`. Если результат изменился и не `prefers-reduced-motion`, запускается анимация вращения 5800 мс с целью `result`, затем колесо фиксируется на результате. Сцена получает уже вычисленный сервером результат.
- При отсутствии WebGL2/ошибке инициализации или потере контекста показывается CSS-фолбэк (круг с числом или «✦»); контейнер имеет `role="img"` и `aria-label` («Колесо рулетки» / «Выпало число N»).
- При размонтировании отменяется `requestAnimationFrame`, очищается таймер, отключается наблюдатель и слушатели, освобождаются ресурсы сцены и рендерера.

### 5.8.6. `CasePanel.vue`, `CaseBox.vue`, `SkinReel.vue`

[`CasePanel.vue`](../../frontend/app/components/lobby/CasePanel.vue):

- Опрос 1 с; часы 250 мс; `CaseView` содержит `phase`, `launchMode` (`AUTO`/`HOST`), `sectors`, `results`, `myResult`, `opensAt`, `serverNow`.
- До результата: список возможных секторов с эффектами (`+N баллов`, диапазон процентов `min…max% от баланса`), статус ожидания («Ведущий запускает кейс…» / отсчёт `AUTO`), для ведущего при `HOST` — кнопка «Запустить кейс» с подтверждением (`sessions.caseSpin` с `{ roundId }`).
- После `RESULT`: `revealed` выставляется через `CASE_REEL_DURATION_MS` (4200 мс) или сразу при `prefers-reduced-motion` (или если результатов нет); эмитится `revealed` в `GamePanel`. Ведущий и общий экран видят все результаты (`results`), игрок — только свой (`myResult`), с эффектом (`POINTS` или `PERCENT`), изменением (`±N`, пометка «с учётом модификатора», если `change !== baseAmount`) и новым балансом.
- Визуальная лента — `SkinReel` с элементами `caseReelItems(state.sectors)` (только секторы с `weight > 0`).

[`SkinReel.vue`](../../frontend/app/components/lobby/SkinReel.vue):

- Пропсы `items`, `resultId`, `display`. `caseReelStrip(items, resultId)` строит 31 ячейку, где на позиции `CASE_REEL_WINNER_INDEX = 24` стоит сектор с `id === resultId`; остальные заполнены секторами по кругу — декоративные ячейки не выбирают исход.
- При появлении `resultId` лента (с `requestAnimationFrame` и CSS-переходом 4200 мс) прокручивается к выигрышной ячейке; при `prefers-reduced-motion` сразу ставится позиция 24. Есть маркер по центру, `role="img"` с подписью, спрайт `assets/case/skins-sprite.png` (6×2 кадра, `background-position` по `spriteIndex`), проверка загрузки спрайта с текстовым плейсхолдером `?`, пустое состояние «Нет доступных наград».

[`CaseBox.vue`](../../frontend/app/components/lobby/CaseBox.vue) — декоративная CSS-анимация коробки кейса (пропсы `state: 'idle' | 'spinning' | 'open'`, `tone`, `size: 'panel' | 'display'`), полностью `aria-hidden`, с отключением анимаций при `prefers-reduced-motion`. В текущем коде компонент нигде не импортируется (остаётся в библиотеке компонентов).

### 5.8.7. Остальные компоненты лобби

| Компонент | Назначение и поведение |
|---|---|
| [`MarketScale.vue`](../../frontend/app/components/lobby/MarketScale.vue) | Визуализация распределения игроков по двум исходам: количество и процент `playersA/(playersA+playersB)`, двухцветная полоса, общий объём ставок `amountA + amountB` с `toLocaleString('ru-RU')`. Пропс `display` увеличивает кегль для общего экрана; при отсутствии ставок — «Ставок пока нет.» |
| [`MarketRevealVideo.vue`](../../frontend/app/components/lobby/MarketRevealVideo.vue) | Загрузка и показ видео раскрытия исхода на презентации. Загружает blob с Bearer-токеном (`ensureFreshToken`), показывает `<video controls playsinline>`; по `ended` вызывает `finishMarketVideo({ roundId })` и эмитит `completed` с новым `GameView`. При ошибке — «Повторить загрузку» / «Повторить раскрытие результата» |
| [`LobbyPlayers.vue`](../../frontend/app/components/lobby/LobbyPlayers.vue) | Список игроков: счётчик `N / 30`, пустое состояние с подсказкой про ссылку/код, сетка 1 колонка на мобильных / 2 на `sm+`, номер, `PlayerAvatar`, имя (переносится), при `canRemove` — кнопка удаления с `ConfirmInline` (подтверждение по конкретному игроку; если игрок исчез из списка, подтверждение закрывается). На мобильных элементы центрируются |
| [`AutoAdvanceSettings.vue`](../../frontend/app/components/lobby/AutoAdvanceSettings.vue) | Настройка автоперехода: `GET`/`PUT /api/sessions/:id/auto-advance` (`{ seconds, delay }`), чекбокс «Автоматически переходить после ответа» (снятие отправляет `seconds: null`), задержка `NumberInput` 3–120 с, кнопка «Применить» активна при изменении `delay`; валидация диапазона, тексты ошибок/статусов, `aria-busy` |
| [`AnimatedBalance.vue`](../../frontend/app/components/lobby/AnimatedBalance.vue) | Анимация изменения баланса: стартует со `balance - change`, через 500 мс за 700 мс доезжает до `balance` (округление на каждом кадре); при `change === 0` или `prefers-reduced-motion` показывает целевое значение сразу; доступность — `aria-label="N баллов"`, видимый текст `aria-hidden` |
| [`InviteQr.vue`](../../frontend/app/components/lobby/InviteQr.vue) | Генерация QR-кода локально через пакет `qrcode` (`QRCode.create(url, { errorCorrectionLevel: 'M' })`) и рендер в SVG (`path` из модулей). Внешние сервисы не используются. При пустом `url`/ошибке — текстовая заглушка «QR-код недоступен. Используйте код игры или ссылку.»; SVG имеет `role="img"` и `aria-label` |
| [`PlayerAvatar.vue`](../../frontend/app/components/ui/PlayerAvatar.vue) | Круглый аватар из 20 локальных SVG (`utils/avatars.ts`): `resolvedAvatarId` берёт валидный `avatar` или детерминированный fallback по имени/ID; `avatarTone` задаёт цвет кольца; размеры `xs/sm/md/lg/xl`; `highlight` включает пульсирующее кольцо (отключается при `prefers-reduced-motion`); `role="img"` с подписью |

## 5.9. Презентация `sessions/[id]/display.vue`

[`frontend/app/pages/sessions/[id]/display.vue`](../../frontend/app/pages/sessions/%5Bid%5D/display.vue) — вложенный маршрут с `layout: false` и `middleware: auth`. Родительская страница `sessions/[id].vue` определяет `isDisplay` по пути (`endsWith('/display')`) и рендерит только `<NuxtPage />`. Страница не содержит элементов управления: только просмотр состояния, которое ведёт сервер и ведущий.

### 5.9.1. Устройство

- **Фиксированный холст**: `.presentation-stage` имеет ширину 1920 px и `min-height: 1080px` (константы `STAGE_WIDTH = 1920`, `STAGE_HEIGHT = 1080`), позиционируется по центру (`left: 50%; top: 50%; translate(-50%, -50%)`).
- **Масштабирование**: `fitScale = min(viewportWidth / 1920, viewportHeight / max(contentHeight, 1080))`, где `viewport` обновляется на `window.resize`, а `contentHeight` измеряется `ResizeObserver` по `stage.scrollHeight` (высота может вырасти, если контента больше 1080 px; тогда холст масштабируется по высоте). `ResizeObserver` подключается в `onMounted`, отключается в `onBeforeUnmount`. Никакой прокрутки у зрителя нет — весь холст вписывается в экран.
- **Опрос**: `refresh()` выполняет последовательно `sessions.get(id)`, затем при `RUNNING`/`FINISHED` — `sessions.game(id)`, затем в зависимости от типа этапа и наличия `roundId` — `sessions.displayJeopardy(id)`, `sessions.auction(id)`, `sessions.roulette(id)` или `sessions.case(id)`. После каждого цикла (успех или ошибка) — `setTimeout(refresh, 1000)`. Остановка — по `stopped` в `onBeforeUnmount`.
- **Часы**: `setInterval(250 мс)` обновляет `now`; `offset = Date.parse(nextGame.serverNow) - Date.now()` — смещение часов относительно сервера. Отсчёты считаются от `deadline`/`opensAt` с учётом `offset`.
- **Сопоставление снимков**: `matchingBoard`, `matchingAuction`, `matchingRoulette`, `matchingCase` применяются только если `roundId` и `phase` совпадают с текущим `game` — чтобы не показать устаревший снимок от предыдущего раунда.
- **Задержка раскрытия**: для `ROULETTE` — `rouletteRevealed` через 5.8 с после появления `result` (сразу при `prefers-reduced-motion`); для `CASE` — `caseRevealed` через `CASE_REEL_DURATION_MS` (4200 мс) после перехода в `RESULT` (сразу при `prefers-reduced-motion` или пустых результатах). До этого показываются «Колесо вращается…» / «Кейс крутится…».
- **Что не показывается до результатов**:
  - вопрос в `PREPARING` — не выводится, показывается пилюля «Начало через N сек.»;
  - правильные ответы/исходы — подсветка и `✓` появляются только в `RESULT` (для кейса/рулетки — после `revealReady`);
  - рейтинг и изменения балансов — только при `FINISHED` либо при `revealReady` (фаза `RESULT` и, для рулетки/кейса, завершённая анимация раскрытия); `showLeaderDraw` — аналогично;
  - `MarketScale` — только если `game.marketStats?.visibleToPlayers`;
  - видео раскрытия рынка — только при `phase === 'AWAIT_RESULT' && game.marketVideoStarted && game.marketVideoId` (то есть после команды ведущего «Показать видео на презентации»); сам заданный исход к этому моменту не показывается;
  - изображения вопроса/ответа: `MediaImage` в вопросе — если `image` есть и тип `MARKET` или фаза `RESULT`; в блоке рынка/квиза — то же условие.
- **Пропсы/контекст**: `session` (`HostLobbySession`), `game`, `board`, `auction`, `roulette`, `caseState`; ссылка-приглашение строится через `useInviteUrl(session)`.

### 5.9.2. Раскладка состояний

| Состояние | Что показывается |
|---|---|
| Ошибка связи | Верхний баннер `role="alert"`: «Связь потеряна. Восстанавливаем подключение…» (данные предыдущего успешного снимка остаются на экране) |
| Загрузка | «Загружаем игру…» (`role="status"`) |
| `session.status === 'LOBBY'` | Логотип, «Присоединяйтесь к игре», крупный код комнаты (шрифт display, `tracking`), QR-код (`InviteQr`, 176 px), подписи «Отсканируйте QR-код или введите код игры», «Игроки · N / 30», сетка до 6 колонок с аватарами и именами или «Игроки скоро появятся — покажите им код на экране.» |
| Финал (`game.status === 'FINISHED'`) | Логотип, «Мероприятие завершено», крупный заголовок «Игра завершена»; в боковой колонке — рейтинг и бросок лидера (если был) |
| Шапка активного этапа | «Этап» + `stageTitle`; пилюля «Начало через N сек.» в `PREPARING` или «N сек.» в `OPEN` |
| Кейс (`CASE`) | Панель: подпись «Лента игрока: имя» (первый результат), `SkinReel display`, статус ожидания/запуска, после раскрытия — «Результаты кейса»: сетка 2 или 3 колонки (при > 8 результатов), аватар, имя, сектор, `±N баллов` (с пометкой о модификаторе), баланс; при отсутствии результатов — «Нет результатов: в раунде не было активных игроков.» |
| Рулетка (`ROULETTE`) | `RouletteWheel` (до 760 px шириной), статус «Приём ставок» / «Колесо вращается…» / «Выпало: N · цвет» |
| Аукцион (`AUCTION`) | Бейдж «Лот» / «Лот · итог», название и описание лота, изображение лота (`MediaImage`), текущая ставка или победитель с суммой, лидер с аватаром (в процессе торгов) |
| Поле «Своей игры» (`matchingBoard.phase === 'BOARD'`) | Статус выбора вопроса: голосование `N / M`, очередь `Вопрос выбирает имя`, «Ведущий выбирает вопрос»; таблица-поле с липким столбцом «Баллы», категориями в шапке и ячейками `?` / `✓` / `—`; при большом числе категорий — горизонтальная прокрутка (min-width) |
| Видео рынка | `MarketRevealVideo` (если `AWAIT_RESULT`, видео запущено и есть `videoId`) с `@completed="game = $event"` |
| Вопрос (викторина/рынок/вопрос «Своей игры») | Панель с вопросом: `BlocksView` крупным кеглем (`3.75rem`, `font-weight: 700`, `presentation-question`) для richText-массива блоков или текстовый заголовок `5xl`; изображение (`MARKET` или `RESULT`); `MarketScale` для рынка при видимости игрокам; варианты ответов в сетке 2 колонки, в `RESULT` правильные подсвечиваются `sage` и `✓`; «Отвечает: имя» (`respondentName`), в `RESULT` — «✓ Ответ верный» / «✕ Ответ неверный» и ответ `BlocksView` |
| Боковая колонка (760 px) | Появляется при `showScores || showLeaderDraw`: карточка броска лидера (грань кубика, аватар, «имя · выпало face из sides», «Баланс: before → after» или «Баланс не изменился») и карточка «Рейтинг» (сетка 2 или 3 колонки при > 12 игроков, аватар, место, имя, баланс, в `RESULT` — изменение в скобках) |
| Прочее | Если сессия есть, но ещё нет `game` с `roundId` и не финал — «Сессия завершена.» |

Доступность и анимации: у таймеров `role="timer"`, у статусов `role="status"`/`role="alert"`; анимация появления результатов кейса `case-reveal` отключается при `prefers-reduced-motion`; шрифты вопросов переопределены в scoped-стиле через `:deep(.tiptap-render)` и `:deep(.prose-content)`.

## 5.10. Редакторы

### 5.10.1. Коллекция и карточки — `pages/decks/[id].vue`

Страница использует `EditorChrome` (липкая шапка с возвратом, заголовком/редактором названия, статусом сохранения, инструментом настроек, кнопкой предпросмотра/тренировки, меню пользователя, сайдбаром «Последние коллекции»).

`useDeckCategories` ведёт список категорий Jeopardy, операции с ним и отложенное сохранение названий. `useDeckCardOrder` обрабатывает перетаскивание и запись позиций карточек; кнопки и клавиатура вызывают ту же операцию изменения порядка. Страница координирует загрузку, подтверждение удаления, сохранение активной карточки и ожидание записи при уходе.

Данные и сохранение:

- `useCards(deckId)` ([`composables/content/useCards.ts`](../../frontend/app/composables/content/useCards.ts)) — список карточек и операции `list/create/update/remove`.
- Начальная загрузка (`onMounted`): `decks.get`, `users.me`, `cards.list`; `canEdit = deck.ownerId === user.id`; для `JEOPARDY` загружаются категории; выполняется ленивая нормализация legacy-карточек (`normalizeCard` — разделение `front` по `->`/`→`, read-only для неоднозначных), неподдерживаемые карточки помечаются read-only; последние 10 коллекций подтягиваются из `localStorage` (`recent-decks`).
- **Автосохранение названия** (`DeckTitleEditor.vue`): debounce 600 мс, оптимистичная запись `PATCH /api/decks/:id/title`, защита от гонок через `generation`, откат/повтор при ошибке (тост с «Повторить»/«Вернуть значение»), статусы `saved/saving/dirty/error`.
- **Автосохранение карточки** (`useCardDraft`, [`composables/content/useCardDraft.ts`](../../frontend/app/composables/content/useCardDraft.ts)): один черновик на карточку (JSON-копия от Vue-прокси), debounce 900 мс, ревизии защищают правки во время PUT, цикл `doSave` досохраняет trailing-изменения; `flush()` — барьер, возвращающий `false` только при реальной ошибке. `persistCard` в странице заменяет карточку в списке ответом сервера и обновляет историю.
- **Карточка** (`CardListItem.vue` + `CardEditor.vue`): в активном состоянии — редактор с рамкой `teal`; в неактивном — read-only «как блок в Notion» (клик/Enter/Пробел активируют редактирование, если карточка не read-only). В активном редакторе:
  - `RichTextEditor` — один Tiptap-документ на карточку: вопрос и ответ разделены узлом-разделителем (в `richText.ts` — `horizontalRule`/`ANSWER_DIVIDER`); пустой документ всегда содержит абзац и разделитель; синхронизация `modelValue` с `deep: true`; редактирование только на клиенте (`ClientOnly`), автофокус при монтировании; кнопка «+» слева от блока открывает меню вставки (`BLOCK_COMMANDS`: абзац, заголовки 1–3, списки, таблица, изображение, разделитель), `/` открывает `SlashMenu` (навигация стрелками, выбор Enter, Escape закрывает); `BubbleMenu` — жирный, курсив, зачёркнутый, заголовок; при активной таблице — панель действий (добавить/удалить строку/столбец, удалить таблицу);
  - Tiptap-расширения: `StarterKit` (заголовки 1–3, ссылки с `openOnClick: false`, `autolink`), `TableKit` (resizable), `Placeholder`, `SlashCommand` (`onImage` открывает диалог изображения);
  - `MediaUpload` в `<dialog>` «Изображение ответа» (JPEG/PNG до 10 МБ); превью `MediaImage`;
  - для квиза (не «Своя игра») — блок «Варианты ответа»: список `draft.quizOptions` (по умолчанию `['', '']`), чекбоксы правильных (`correctOptions`, синхронизируется с legacy `correctOption`), добавление/удаление варианта, правило проверки `ANY`/`ALL`;
  - для «Своей игры» — выбор категории (`USelectMenu` с поиском) и стоимость вопроса (`NumberInput` 1…1 000 000, по умолчанию 100);
  - индикатор статуса (`dirty/saving/saved/error`) эмитится в шапку.
- **Категории «Своей игры»** (панель над списком): добавление (`POST .../categories`), переименование с debounce 800 мс и очередью запросов на категорию (`categoryRequests`), перемещение ↑/↓ с предварительным `flushCategoryTitles()` (сохранение всех отложенных названий), удаление с `window.confirm` (текст напоминает сначала перенести карточки) и предварительным сохранением активной карточки. При поиске категорий (если > 10) — фильтр по названию. `ensureJeopardyDefaults()` при переводе коллекции в `JEOPARDY` создаёт категорию по умолчанию «Общие вопросы», если категорий нет, и назначает её карточкам без категории (`points ?? 100`).
- **Режим коллекции**: переключатель «Викторина»/«Своя игра» в шапке (`switchMode`) и модальное окно «Настройки коллекции» (название, игровой режим, предупреждение о влиянии на уже добавленные этапы). Сохранение идёт через `PATCH /api/decks/:id/game-mode`; при переходе в `JEOPARDY` подгружаются категории и вызывается `ensureJeopardyDefaults()`. Автосохранение настроек в модалке — debounce 800 мс.
- **Создание карточек**: composer внизу списка (`UTextarea`, Enter без Shift создаёт карточку из текста вопроса, blur с непустым текстом — тоже); новая карточка сразу открывается в редакторе; для `JEOPARDY` подставляются первая категория и 100 баллов. Также `addCard('')` создаёт пустую карточку.
- **Порядок карточек**: drag-and-drop за ручку-грип (переносится вся строка как drag image), плюс клавиатурная альтернатива `Alt+↑`/`Alt+↓` на ручке (`aria-keyshortcuts`), при этом сохраняются `position = индекс` для всех карточек последовательными `PUT`, затем список перечитывается; индикаторы вставки сверху/снизу.
- **Удаление карточки**: `window.confirm('Удалить карточку? Это действие нельзя отменить.')`, для активной карточки черновик отбрасывается, затем `DELETE`.
- **Тренировка/предпросмотр** (`DeckTraining.vue`): перед открытием сохраняются изменения активной карточки; для квиза — режим предпросмотра с вариантами ответа и проверкой (клик по варианту показывает правильный/выбранный, для `ALL` — чекбоксы и «Проверить ответ»), для обычной коллекции — «Показать ответ»; навигация «Назад/Далее», прогресс «Карточка X из N · Изучено M» и `<progress>`; вопрос/ответ рендерятся из единого richText-документа (`splitDoc`, `renderDoc`), изображение ответа грузится через `MediaImage`. Если в квизе меньше двух заполненных вариантов или не отмечен правильный — предпросмотр квиза показывает подсказку.
- **Защита от потери изменений**: `beforeunload` при грязных состояниях; `onBeforeRouteLeave` сохраняет категории, настройки и активную карточку, при неудаче отменяет уход; Escape снимает активность карточки (с сохранением).
- **Уведомления** — фиксированный тост справа снизу (`role="alert"`, закрывается кнопкой или через 5 с).

### 5.10.2. Конструктор игры — `pages/games/[id].vue`

`useGameTitle` и `useGameSettings` ведут черновики названия и общих настроек и отправляют правки через общую очередь `useGameAutosave`. `useGameEditor` координирует запись всех правок перед навигацией и открытием лобби.

Страница после декомпозиции выполняет роль композиции: подключает `AppHeader`, `GameEditorHeader`, `GameLegacyNotice`, `GameStagePicker`, `GameStageCard`, `GameStageEditor`, `JeopardyCategoryEditor`, `GameGeneralSettings`, `EmptyState`, `InlineAlert` и `useGameEditor()`. Вся оркестрация состояния находится в `composables/content/game-editor/`.

#### Компоненты и утилиты

- `components/workspace/game-editor/`: `GameEditorHeader` (название с inline-редактированием, статус, шестерёнка общих настроек, крупная кнопка «Играть» с иконкой и микроанимациями), `GameLegacyNotice`, `GameStagePicker`, `GameStageCard`, `GameStageEditor`.
- `components/workspace/game-editor/stages/`: `QuizSettings`, `JeopardySettings` (слот для legacy-редактора категорий), `MarketSettings`, `RouletteSettings`, `CaseSettings`, `AuctionSettings`, `JeopardyCategoryEditor`.
- `utils/game-editor/`: `stageMetadata.ts`, `stagePresentation.ts`, `stageFactories.ts`, `stageOrder.ts`, `stageNormalization.ts` (`cloneStage`, `normalizeStageForSave`, `mergeSavePayload`, `deepEqualJson`), `legacyGame.ts`, `gameValidation.ts`, `validation/*.ts` (отдельные чистые валидаторы шести механик).
- `composables/content/game-editor/`: `useGameEditor` (координатор), `useGameDocument`, `useGameAutosave`, `useGameCollections`, `useJeopardyCategories`, `useGameStageEditor`, `useGameStageOrder`, `useGameLegacyTransfer`, `useGameNavigationGuard`.
- Общие стили `.settings-input` вынесены в `assets/css/main.css`, чтобы поля имели одинаковый вид на странице и в вынесенных компонентах.

#### Состояние и сохранение

- `useGameDocument` владеет подтверждённым серверным документом (`serverGame`), загрузкой (`loadGame`), `revision`, контекстом `gameId/storageKey/generation`, раздельными `loadError`/`saveError`/`conflict` и единственным сетевым `write()` (`PUT /api/events/:id` с `{ title, revision, stages, initialBalance, transition, dynamicBalance }`). Устаревшие ответы и ответы для другой игры/пользователя отбрасываются по контексту.
- `useGameAutosave` — единая очередь записи: debounce для названия 700 мс, общих настроек и настроек этапа 900 мс; одновременно выполняется не больше одного запроса; правки во время запроса получают новую версию и сохраняются trailing-циклом; ответ старой версии не перезаписывает более свежий ввод; ошибка сохраняет локальные формы; конфликт ревизий (409) прекращает автоматические повторы и требует обновления. `flush()` — барьер для открытия лобби и ухода со страницы; `cancelScheduled()` отменяет запланированную операцию (например Escape при переименовании). Состояния: `idle/dirty/saving/saved/error/conflict`.
- Формы этапа и общие настройки поднимают снимки перед отправкой; нормализация `maxBet` выполняется на копии, без мутации формы. Сворачивание настроек этапа/общих настроек при грязном состоянии сохраняет изменения (или оставляет форму открытой с ошибкой), а не сбрасывает их. Удаление этапа очищает форму только после подтверждения сервера.
- `useGameCollections`: загрузка коллекций страницами по 100 (`decks.list`, только `QUIZ`/`JEOPARDY`), индексация, доступные для добавления, отдельная проверка доступности привязанных коллекций по `decks.get` (`checking/available/unavailable/unknown`, 403/404 = `unavailable`, сеть = `unknown`), сброс при смене пользователя.
- `useJeopardyCategories`: подгрузка карточек для legacy-категорий с защитой от устаревших ответов, выбор коллекции, поиск до 50 результатов, добавление/перемещение/удаление категорий; запросы карточек не идут для других механик без необходимости.
- `useGameStageEditor`: редактируемая копия этапа, `editRevision`, `stageDirty` через каноническое `deepEqualJson`, открытие/закрытие/сброс/подтверждение удаления.
- `useGameStageOrder`: drag-and-drop с `setDragImage`, подсветкой цели и клавиатурными ↑/↓; перестановка идёт через единый механизм сохранения документа.
- `useGameLegacyTransfer`: проверки формата/типов/лишних полей (`legacyGame.ts`), снимок, `revision: 0`, сверка ответа, удаление локальной записи только после подтверждения и неизменности, навигация без ложного guard-предупреждения.
- `useGameNavigationGuard`: единый `beforeunload`, `onBeforeRouteLeave`/`onBeforeRouteUpdate`, принудительный `flushAll`, обход guard только для программных переходов (legacy-редирект, лобби, перенос).

#### Пользовательские сценарии

- **Загрузка**: `events.get(id)`; при 404 и наличии локального черновика — `?local=1` без предупреждения guard. В локальном режиме доступны просмотр, JSON-дамп и «Перенести на сервер».
- **Общие настройки**: `GameGeneralSettings` — стартовый баланс 0…1 000 000, автопереход и задержка 3…120 с, динамический баланс в раскрываемой секции (штрафы/бонусы местам, кубик лидера, порог 0…1 000 000 000, граней 1…6); валидация в `validateGeneralNumbers`/`validateDynamicBalance`.
- **Этапы**: список между «Лобби» и «Результаты»; карточка этапа показывает номер, тип (бейдж-подпись скрывается, если совпадает с названием), заголовок (рынок — текст события), подзаголовок (коллекция или подсказка), предупреждение о недоступной коллекции; действия ↑/↓, настройки, удаление с `ConfirmInline`.
- **Механики** (разметка в компонентах `stages/`, ограничения сохранены прежними): `QUIZ` — коллекция, время 1…3600, баллы/бонус/штраф 0…1 000 000; `JEOPARDY` — выбор вопроса `HOST/VOTE/ROUND_ROBIN`, закрытие `ALL/HOST`, время готовности, `manualBonusPercent` 100…1000, штраф `null`/0…1 000 000, legacy-категории с предпросмотром; `MARKET` — событие/медиа/видео, исходы, пресет исхода, время 1…3600, ставки, правила noWinners/noBets; `ROULETTE` — время, минимальная ставка, 5 коэффициентов (шаг 0.01), 37 весов; `CASE` — режим запуска, секторы с весами/баллами/процентами; `AUCTION` — режимы торгов/шага, время/продление, лоты с медиа и начальной ценой.
- **Валидация** вынесена в чистые функции `validation/*.ts`, возвращающие `ValidationIssue[]`; сообщения сохранены прежними, `saveStageSettings` больше не содержит длинных условий.
- **Добавление этапа**: `GameStagePicker` — коллекция (`QUIZ`/`JEOPARDY`) или готовые механики с прежними дефолтами фабрик.
- **Открытие лобби**: `openLobby` сначала подтверждает все изменения через `flushAll()`, затем `useOpenLobby` (409 с подтверждением `replaceExisting`) и программный переход на `/sessions/:id`; ошибки лобби в отдельном `lobbyError`.

### 5.10.3. Диалоги и карточки коллекций

- [`DeckCreateDialog.vue`](../../frontend/app/components/workspace/DeckCreateDialog.vue): модальный диалог через `Teleport` + `role="dialog" aria-modal="true"` (клик по подложке и Escape закрывают, если не идёт сохранение). Поля: название (обязательное, до 200), описание, тип коллекции («Обычная коллекция» / «Игровая коллекция»), для игровой — режим «Викторина»/«Своя игра», выбор стартовых карточек из шаблонов `collectionTemplates` (фильтруются по `mode`) или пустая коллекция. Автофокус на названии; при выборе шаблона подставляется его название, если поле пустое или содержит название другого шаблона. Создание: `POST /api/decks` с `{ title, description, isPublic: false, type }`; затем для шаблона — `createBatch` карточек, а для `JEOPARDY` ещё и создание категорий с сопоставлением `categoryId`; для пустой «Своей игры» создаётся категория по умолчанию. Ошибки на каждом этапе обрабатываются: частично созданная коллекция всё равно возвращается через `created`, чтобы пользователь мог продолжить в редакторе.
- [`CollectionCard.vue`](../../frontend/app/components/workspace/CollectionCard.vue): карточка коллекции с иконкой, бейджем типа (`Викторина`/`Своя игра`/`Коллекция`), названием-ссылкой, описанием (2 строки, `line-clamp-2`; при отсутствии — «Без описания»), датой изменения (`formatEditedAt` — «сегодня/вчера в HH:MM» или «D месяц в HH:MM»), кнопками «Открыть», переименовать и удалить. Переименование и удаление — модальные диалоги через `Teleport`; переименование `PATCH /api/decks/:id/title`, удаление — `DELETE /api/decks/:id` (через `apiEndpoints.decks.get` с переопределённым методом), с предупреждением «Коллекция … и все её карточки будут удалены. Отменить удаление нельзя.».

## 5.11. Дизайн-система и доступность

### 5.11.1. Токены и тема

[`frontend/app/assets/css/main.css`](../../frontend/app/assets/css/main.css):

- `color-scheme: light`; светлая ретро-палитра: `--terracotta #D95F3E`, `--orange #F29849`, `--peach #FCD6A6`, `--sage #7BAAA3`, `--teal #338E9B`, `--navy #1C4D71`;
- семантические токены: `--color-canvas #FBF1E2`, `--color-surface #FFF9F0`, `--color-raised #F6E2C4`, `--color-divider #DFC29C`, `--color-card-divider` (смесь divider с прозрачностью), `--color-text #163A56`, `--color-muted #58696F`, `--color-link #1F6E7C`, `--color-primary #B94B30`, `--color-primary-hover #A03E26`, `--color-accent #D95F3E`, `--color-secondary #338E9B`, `--color-focus #1F6E7C`, `--color-danger #B3261E`, `--color-warning #A65E10`, `--radius-control 0.75rem`;
- фон `body` — кремовая «бумага» с тремя CSS-градиентами (тёплое пятно сверху, sage-пятно справа, точечная сетка 22 px), `background-attachment: fixed`; `::selection` — peach; принудительный светлый `color-scheme` для полей ввода и переопределение автозаполнения;
- глобальный `:focus-visible` — `outline: 2px solid var(--color-focus); outline-offset: 2px`;
- `prefers-reduced-motion: reduce` — отключает плавную прокрутку и сокращает все анимации/переходы до 0.001 ms;
- компонентные классы: `.heading-display`, `.eyebrow`, `.retro-card`, `.retro-card-hover`, `.retro-panel`, `.btn`, `.btn-primary`, `.btn-secondary`, `.btn-ghost`, `.btn-danger`, `.btn-danger-solid`, `.icon-btn`, `.retro-field`, `.badge` + цветные `.badge-{terracotta,teal,sage,orange,navy}`, `.link`, `.empty-state`, `.skeleton`;
- точечные исправления Nuxt UI: явно объявлены утилиты `.start-0`, `.end-0`, `.ps-7…12`, `.pe-7…12` (иначе позиционирование иконок из `node_modules` не попадает в content Tailwind), `.form-select { appearance: none }` — нативная стрелка скрыта, так как у `USelect` своя иконка.

[`fonts.css`](../../frontend/app/assets/css/fonts.css): локальные `@font-face` без рантайм-запросов — `Golos Text` (400–900, кириллица/латиница, 4 сабсета), `Russo One` (400, 3 сабсета), запасные `Onest` и `Unbounded` (variable woff2). Лицензии OFL лежат рядом со шрифтами в `assets/fonts/*/OFL.txt` и в `docs/design/fonts/`.

### 5.11.2. Общие компоненты

| Компонент | Роль |
|---|---|
| `ui/PageHeader.vue` | Заголовок страницы (`eyebrow`, `title`, `subtitle`) и слот действий |
| `ui/StatusBadge.vue` | Бейдж статуса с тонами (`neutral/terracotta/teal/sage/orange/navy/danger`); статус всегда дублируется текстом/иконкой |
| `ui/InlineAlert.vue` | Инлайн-сообщение с тонами `info/success/warning/error`, иконкой-знаком (`i`, `?`, `!`, `?`), ролями `status`/`alert` и слотом действий |
| `ui/EmptyState.vue` | Пустое состояние: иконка в рамке, заголовок, пояснение, слот действий |
| `ui/ConfirmInline.vue` | Подтверждение опасного действия в контексте (не модалка): заголовок, последствия, `busy`, кнопки подтверждения (`btn-danger-solid`) и отмены; `role="group"` с `aria-label` |
| `ui/NumberInput.vue` | Числовое поле в единой ретро-рамке без нативного спиннера: `input type="number"` c `min/max/step`, кастомные кнопки ↑/↓ (шаг, округление до 1e-6, границы, `tabindex="-1"`), состояния `disabled`, `invalid` (`aria-invalid`, `aria-describedby`), `focus-within` |
| `ui/ConfettiField.vue` | Декоративное конфетти (30 частиц, CSS-анимации, `aria-hidden`), отключается при `prefers-reduced-motion` |
| `base/AppIcon.vue` | Реестр 40 SVG-иконок (solid/regular), принимает `name: IconName`, `size`; рендер через `v-html`, `aria-hidden="true"` |
| `base/BaseInput.vue` | Базовое поле ввода 48 px (`retro-field min-h-12`) со слотом `trailing` (используется в `AuthForm` для кнопки показа пароля) |
| `brand/BrandLogo.vue` | Логотип «67 CARDS — играй и учись» со ссылкой (по умолчанию `/cards`, на `/join` передаётся `to="/join"`) |
| `brand/Logo3D.vue` | 3D-логотип на приветственном экране (вращающаяся плитка «67» и веер карт), декоративный |

### 5.11.3. Адаптивность

- Приложение в целом mobile-first: базовые классы рассчитаны на узкий экран, расширения — через `sm:`, `lg:`.
- Игрок (`/join`, игровые панели, `LobbyPlayers`, `PlayerAvatar`, `DeckTraining`) проверялся под 320×568, 360×800, 390×844 (по документации `docs/design/frontend-redesign.md`); в панелях на `max-sm` контент центрируется (`max-sm:text-center`, `max-sm:justify-center`), шапки и статусы переносятся.
- Рабочие экраны автора/ведущего: контейнеры `max-w-[1312px] px-4 sm:px-8 lg:px-16`, сайдбар `EditorChrome` на `md:` превращается в боковую колонку 56, на мобильном — в верхний блок; дизайн рассчитан на 1024×768, 1280×800, 1440×900.
- Общий экран — фиксированный холст 1920×1080 с масштабированием (5.9).

### 5.11.4. Доступность

- Контраст: для текста и кнопок используются затемнённые производные палитры (`brand-primary #B94B30` с белым текстом, `text #163A56` на `surface #FFF9F0`, `muted #58696F`, `danger #B3261E`, `focus #1F6E7C`); исходные яркие цвета — для заливок, декора и крупных заголовков.
- Цели ≥ 44 px: `min-h-11` (44 px) у кнопок, `icon-btn` 44×44, `min-h-12` у полей ввода входа, кнопки чисел рулетки `min-h-11`, ячейки поля «Своей игры» `min-h-11`/`sm:min-h-14`.
- `focus-visible` описан глобально и повторён в компонентных классах; у ссылок/кнопок контрастное кольцо/подчёркивание.
- Статусы не только цветом: бейджи и алерты сопровождаются знаками `✓`, `!`, `✕`, значками и ролями `status`/`alert`/`timer`; в рейтинге места — числа в кружках.
- Drag-and-drop имеет клавиатурные альтернативы: карточки в редакторе — `Alt+↑/↓`; этапы игры — кнопки ↑/↓ (и drag-ручка с подсказкой).
- Формы: `label`/`sr-only`-подписи, `aria-label` на иконочных кнопках, `aria-expanded`, `aria-pressed`, `aria-current`, `aria-invalid`, `aria-describedby`, `aria-busy`, `role="dialog" aria-modal="true"` у модалок.
- `prefers-reduced-motion` учитывается в глобальном CSS, `RouletteWheel`, `SkinReel`, `CasePanel`, `RoulettePanel`, `GamePanel`, `AnimatedBalance`, `PlayerAvatar`, `ConfettiField`, `display.vue` и `join.vue`.
- Медиа-запросы и `<dialog>` для изображения карточки; язык интерфейса — русский, с русскими формами множественного числа (`коллекция/коллекции/коллекций`, `игра/игры/игр`, `этап/этапа/этапов`).

### 5.11.5. Недавние UX-исправления (по текущему коду)

- В `GamePanel` для одиночного ответа квиза кликабельна вся карточка варианта (кнопка на всю ширину), с состояниями «Отправляем…» и «Ответ принят ✓»; для `ALL` остались чекбоксы и общая кнопка «Ответить».
- На мобильных панели и списки центрируются (`max-sm:text-center`, `max-sm:justify-center`, `text-left` внутри кнопок ответов/блоков), а `LobbyPlayers` перестраивается в колонку.
- Убраны дублирующие серые подписи, которые ничего не добавляли: «Вопрос появится после отсчёта.», «Раунд завершён.», «Итоговый рейтинг — ниже.», «Откройте экран презентации…», «вручную · с записью в журнал» в `GamePanel`.
- В `RoulettePanel`/`CasePanel` итоги и рейтинг в `GamePanel` появляются только после остановки колеса/раскрытия кейса (событие `revealed`), чтобы не показывать изменения баланса раньше времени.
- Числовые поля переведены на `NumberInput` (единая рамка, кастомные стрелки), в `decks/[id].vue` и `CardEditor.vue` селектам добавлен правый отступ `!pr-10` под иконку стрелки (`retroSelectClass`), а в `main.css` явно заданы утилиты позиционирования иконок и скрыта нативная стрелка `select`.
- В `CardListItem` read-only карточка оформлена как «сплошняк» без рамки; в `decks/[id].vue` удалён лишний вертикальный отступ у composer, кнопка-грип вынесена в отдельную колонку, длинные названия переносятся (`break-words`).
- В `display.vue` сцена масштабируется `ResizeObserver` по фактической высоте контента, добавлены баннеры ошибок/статусов и крупные размеры под 1920×1080.

## 5.12. Работа с медиа

| Задача | Механизм |
|---|---|
| Показ защищённого изображения | `MediaImage.vue`: `fetch` с Bearer (`ensureFreshToken`) или `X-Player-Token` → `Blob` → `URL.createObjectURL` → `<img>`; отзыв старых URL; состояния загрузки/ошибки. CSP разрешает `blob:` для `img-src` |
| Загрузка изображения карточки/события/лота | `MediaUpload.vue`: `<input type="file" accept="image/jpeg,image/png">` (скрыт, доступная `label`), проверка JPEG/PNG и 10 МБ, `FormData` с полем `file`, `POST` на переданный путь (`/api/decks/:deckId/images` или `/api/events/:eventId/images`), Bearer-токен, возврат `id`, превью через `MediaImage`, удаление — сброс `imageId` в `null` |
| Загрузка видео раскрытия рынка | `MarketVideoUpload.vue`: `POST /api/events/:eventId/market-videos`, MP4 до 50 МБ; отображается только при заданном заранее исходе; после загрузки доступно «Заменить видео»/«Убрать видео» |
| Показ видео на презентации | `MarketRevealVideo.vue`: скачивание blob с Bearer-токеном, `AbortController`, `<video controls playsinline>`; по окончании — `POST /api/sessions/:id/game/market/video/finished`; при ошибке — повторы. CSP разрешает `blob:` для `media-src` |
| Игровые изображения | `GamePanel`, `JeopardyPanel`, `AuctionPanel`: пути `/api/sessions/:sessionId/game/images/:imageId` (ведущий) и `/api/lobby/:sessionId/game/images/:imageId` (игрок, с `player-token`) |
| Спрайт кейса | `SkinReel.vue` использует статический `assets/case/skins-sprite.png`, встроенный в сборку; предварительная проверка загрузки через `new Image()` и текстовый фолбэк |
| Аватары | 20 SVG в `assets/avatars/`, импортируются как `?url` в `utils/avatars.ts`; выбор игрока хранится в `localStorage` под ключом `67cards:avatar` |

## 5.13. Сборка, проверки и ограничения

### 5.13.1. npm-скрипты

В `frontend/package.json` определены только:

| Скрипт | Команда | Назначение |
|---|---|---|
| `dev` | `nuxt dev` | Dev-сервер на `127.0.0.1:3000`, приложение на `/67-cards/` |
| `build` | `nuxt build` | Сборка (для Node-сервера/превью) |
| `generate` | `nuxt generate` | Статическая генерация SPA в `.output/public` (`index.html`, `200.html`, `_nuxt/`) |
| `preview` | `nuxt preview` | Локальный предпросмотр production-сборки |
| `postinstall` | `nuxt prepare` | Генерация `.nuxt` и типов |
| `lint` / `lint:fix` | `eslint .` / `eslint . --fix` | ESLint через `@nuxt/eslint`; в `eslint.config.mjs` из проверки исключён вендорный `app/utils/roulette-scene/**` |
| Тесты | нет npm-скрипта | Запускаются вручную: `node --test test/*.test.mjs` из каталога `frontend` |
| Typecheck | нет npm-скрипта | `npx nuxt typecheck` / `npm exec -- nuxt typecheck` |

### 5.13.2. Статическая сборка и деплой

`npm run generate` создаёт статический SPA-бандл в `frontend/.output/public` с `index.html` и `200.html` (fallback для клиентских маршрутов). Исторически статика подходила для GitHub Pages (базовый путь `/67-cards/` и `200.html`), но текущий production-деплой идёт не через GitHub Pages: workflow [`.github/workflows/frontend.yml`](../../.github/workflows/frontend.yml) на Node 24 выполняет `npm ci`, `npm run lint`, `npm run generate` с `NUXT_APP_BASE_URL=/67-cards/` и `NUXT_PUBLIC_API_BASE=https://backend-ssnagin.ssngn.ru/67-cards`, затем по SSH распаковывает архив в `/var/www/67-cards/releases/release.XXXXXXXX`, переключает симлинк `current` и проверяет через `curl`, что `/67-cards/` отдаёт `index.html`, глубокий маршрут (`decks/deploy-check`) — `200.html`, а ассет из `_nuxt/` доступен. Caddy раздаёт статику и делает SPA-fallback на `200.html`. Подробности — в [`07-deployment-and-ops.md`](./07-deployment-and-ops.md).

Важно: для статической сборки `NUXT_PUBLIC_API_BASE` должен указывать на origin (или base-путь) backend без завершающего `/api`, потому что пути эндпоинтов уже начинаются с `/api/...`; при пустом значении статика будет искать API на том же домене, где нет прокси Nuxt (если его не настроить на хостинге).

### 5.13.3. Тесты pure-утилит

В `frontend/test/` 6 файлов на `node:test` + `node:assert/strict` (запуск `node --test test/*.test.mjs`, всего 13 тестов, все проходят на момент проверки):

| Файл | Что проверяет |
|---|---|
| `card-draft.test.mjs` | `useCardDraft`: сохранение правок квиза, когда черновик содержит вложенные Vue-прокси (импортирует composable напрямую и подставляет `ref/computed/reactive`) |
| `case-reel.test.mjs` | `caseReelStrip`/`caseReelItems`: позиция выигрышной ячейки, фильтрация нулевых весов |
| `jeopardy-board.test.mjs` | `boardRows`/`boardQuestion`: выравнивание строк по стоимостям, несколько вопросов одной стоимости |
| `notebook.test.mjs` | `parseCardLine`/`sameCardLine`: разбор строк с `->`/`→` |
| `outline.test.mjs` | `parseOutline`, `outlineCard`, `repairOutlineDeletion`: восстановление ответов при удалении/перестановке карточек |
| `tables.test.mjs` | `setTable`: изменение таблиц без потери остальных блоков |

### 5.13.4. Известные ошибки `nuxt typecheck`

На момент составления раздела `npm exec -- nuxt typecheck` в `frontend/` завершается с кодом 1 и выдаёт 4 ошибки (новые не добавлять):

| Файл | Ошибка |
|---|---|
| `app/pages/decks/[id].vue(600,13)` | `TS2322: Type 'string' is not assignable to type 'number'` — атрибут `rows="1"` у `UTextarea` передан строкой вместо числа |
| `app/utils/apiEndpoints.ts(1,90)` | `TS2307: Cannot find module '~/types/user/auth/userAuth' or its corresponding type declarations` |
| `app/utils/apiEndpoints.ts(2,56)` | `TS2307: Cannot find module '~/types/content/deck' or its corresponding type declarations` |
| `app/utils/apiEndpoints.ts(3,27)` | `TS2307: Cannot find module '~/types/content/card' or its corresponding type declarations` |

(В `apiEndpoints.ts` четыре type-импорта; `../types/content/game` разрешается, а три `~/types/...` — нет.) Ошибки относятся к существующему коду и не мешают `nuxt generate`/`nuxt dev`, поскольку TypeScript-проверка не входит в сборочный конвейер Vite.

### 5.13.5. Ограничения и особенности

- SSR отсутствует: мета-теги и контент рендерятся на клиенте, SEO-страницы не генерируются; статический хостинг требует SPA-fallback на `200.html`.
- Доступ к API из браузера требует корректного `apiBase` и CORS (при внешнем backend) либо работающего прокси `/api/**` (локально/через Nuxt).
- `apiBase` подставляется в рантайме один раз в `00.auth-config.ts`; при гидратации/инициализации до этого плагина `useApi` не должен вызываться (плагин имеет `enforce: 'pre'`, вызывается раньше страниц).
- Мутации, повторяемые после 401, и клиентские повторы ставок/корректировок опираются на серверные `commandId`/ревизии и идемпотентность (см. [`04-live-games.md`](./04-live-games.md) и [`06-api-and-security.md`](./06-api-and-security.md)).
- `useApi` не ретраит сетевые ошибки автоматически; компоненты сами показывают ошибки и кнопки «Повторить»/повторные команды.
- Несколько компонентов библиотеки не используются текущими страницами (`CaseBox.vue`, `InlineDocument.vue`, `Logo3D` используется только на `/`), но оставлены для совместимости/повторного использования.
- Визуальная проверка интерфейса человеком в рамках подготовки этого раздела не выполнялась; утверждения о вёрстке и состояниях основаны на коде и ранее зафиксированных в `docs/design/frontend-redesign.md` автоматизированных проверках.

## Связанные разделы

- [01. Продукт и контекст](./01-product-and-context.md)
- [02. Backend](./02-backend.md)
- [03. Хранение данных](./03-data-storage.md)
- [04. Игровые механики и live-сессии](./04-live-games.md)
- [06. API и безопасность](./06-api-and-security.md)
- [07. Деплой, окружение и эксплуатация](./07-deployment-and-ops.md)
- [08. Тестирование](./08-testing.md)
- Исходные документы: [`docs/DESIGN.md`](../DESIGN.md), [`docs/design/frontend-redesign.md`](../design/frontend-redesign.md), [`docs/design/editor-contract.md`](../design/editor-contract.md), [`docs/DOCKER.md`](../DOCKER.md)
