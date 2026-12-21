package com.cards.modules.games.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Контейнер DTO-моделей игры: настройки всех стадий, черновик и запросы сохранения/публикации.
 * Собирает record-типы конфигурации викторины, рынка, джопарти, аукциона, рулетки и кейса,
 * которые валидируются Bean Validation и передаются между API, игровым движком и хранилищем.
 * Класс-final с приватным конструктором служит только группировкой моделей.
 */
public final class  GameModels {
    private GameModels() {}

    /**
     * Настройки стадии «Викторина»: время на ответ, базовые очки, бонус за скорость и штраф за ошибку.
     * Значения валидируются Bean Validation и используются движком при подсчёте результата ответа
     * (формула начисления описана в EconomyRules.quiz).
     *
     * @param seconds время на ответ в секундах (1–3600)
     * @param points базовые очки за правильный ответ (0–1000000)
     * @param speedBonus максимальный бонус за скорость ответа (0–1000000)
     * @param wrongPenalty штраф за неправильный ответ (0–1000000)
     */
    public record QuizSettings(@Min(1) @Max(3600) int seconds, @Min(0) @Max(1000000) int points,
                               @Min(0) @Max(1000000) int speedBonus, @Min(0) @Max(1000000) int wrongPenalty) {}
    /**
     * Настройки стадии «Рынок прогнозов» — ставки игроков на один из двух исходов.
     * Хранит вопрос, подписи исходов, лимиты ставок, правила приёма ставок и политики
     * «нет победителей» / «нет ставок»; опционально содержит картинку, видео и заранее
     * заданный победивший исход. Валидируется Bean Validation; политики расчёта применяются
     * в EconomyRules.market.
     *
     * @param question текст вопроса (до 500 символов)
     * @param outcomeA подпись исхода A (до 200 символов)
     * @param outcomeB подпись исхода B (до 200 символов)
     * @param seconds время приёма ставок в секундах (1–3600)
     * @param minBet минимальная ставка (0–1000000)
     * @param maxBet максимальная ставка (0–1000000)
     * @param allowChange разрешает ли игроку менять ставку после размещения
     * @param showPool показывать ли игрокам общий банк ставок
     * @param noWinners политика при отсутствии победителей: RETURN, NONE, REWARD или PENALTY
     * @param noWinnersAmount сумма для политик REWARD/PENALTY (0–1000000)
     * @param noBets политика при полном отсутствии ставок: NONE, REWARD или PENALTY
     * @param noBetsAmount сумма для политик REWARD/PENALTY (0–1000000)
     * @param imageId идентификатор картинки вопроса или null
     * @param presetOutcome заранее заданный победивший исход (0 или 1) или null
     * @param videoId идентификатор видео вопроса или null
     */
    public record MarketSettings(@Size(max = 500) String question, @Size(max = 200) String outcomeA,
                                 @Size(max = 200) String outcomeB, @Min(1) @Max(3600) int seconds,
                                 @Min(0) @Max(1000000) int minBet, @Min(0) @Max(1000000) int maxBet,
                                 boolean allowChange, boolean showPool, String noWinners,
                                 @Min(0) @Max(1000000) int noWinnersAmount, String noBets,
                                 @Min(0) @Max(1000000) int noBetsAmount, UUID imageId,
                                 @Min(0) @Max(1) Integer presetOutcome, UUID videoId) {
        /**
         * Совместимый конструктор настроек рынка без картинки, заданного исхода и видео.
         *
         * @param question текст вопроса
         * @param outcomeA подпись исхода A
         * @param outcomeB подпись исхода B
         * @param seconds время приёма ставок в секундах
         * @param minBet минимальная ставка
         * @param maxBet максимальная ставка
         * @param allowChange разрешить изменение ставки
         * @param showPool показывать общий банк
         * @param noWinners политика при отсутствии победителей
         * @param noWinnersAmount сумма политики при отсутствии победителей
         * @param noBets политика при отсутствии ставок
         * @param noBetsAmount сумма политики при отсутствии ставок
         */
        public MarketSettings(String question, String outcomeA, String outcomeB, int seconds, int minBet, int maxBet,
                              boolean allowChange, boolean showPool, String noWinners, int noWinnersAmount, String noBets, int noBetsAmount) {
            this(question, outcomeA, outcomeB, seconds, minBet, maxBet, allowChange, showPool, noWinners, noWinnersAmount, noBets, noBetsAmount, null, null, null);
        }
        /**
         * Совместимый конструктор настроек рынка без заданного исхода и видео.
         *
         * @param question текст вопроса
         * @param outcomeA подпись исхода A
         * @param outcomeB подпись исхода B
         * @param seconds время приёма ставок в секундах
         * @param minBet минимальная ставка
         * @param maxBet максимальная ставка
         * @param allowChange разрешить изменение ставки
         * @param showPool показывать общий банк
         * @param noWinners политика при отсутствии победителей
         * @param noWinnersAmount сумма политики при отсутствии победителей
         * @param noBets политика при отсутствии ставок
         * @param noBetsAmount сумма политики при отсутствии ставок
         * @param imageId идентификатор картинки вопроса или null
         */
        public MarketSettings(String question, String outcomeA, String outcomeB, int seconds, int minBet, int maxBet,
                              boolean allowChange, boolean showPool, String noWinners, int noWinnersAmount, String noBets, int noBetsAmount, UUID imageId) {
            this(question, outcomeA, outcomeB, seconds, minBet, maxBet, allowChange, showPool, noWinners, noWinnersAmount, noBets, noBetsAmount, imageId, null, null);
        }
        /**
         * Совместимый конструктор настроек рынка без видео.
         *
         * @param question текст вопроса
         * @param outcomeA подпись исхода A
         * @param outcomeB подпись исхода B
         * @param seconds время приёма ставок в секундах
         * @param minBet минимальная ставка
         * @param maxBet максимальная ставка
         * @param allowChange разрешить изменение ставки
         * @param showPool показывать общий банк
         * @param noWinners политика при отсутствии победителей
         * @param noWinnersAmount сумма политики при отсутствии победителей
         * @param noBets политика при отсутствии ставок
         * @param noBetsAmount сумма политики при отсутствии ставок
         * @param imageId идентификатор картинки вопроса или null
         * @param presetOutcome заранее заданный победивший исход (0 или 1) или null
         */
        public MarketSettings(String question, String outcomeA, String outcomeB, int seconds, int minBet, int maxBet,
                              boolean allowChange, boolean showPool, String noWinners, int noWinnersAmount, String noBets, int noBetsAmount, UUID imageId, Integer presetOutcome) {
            this(question, outcomeA, outcomeB, seconds, minBet, maxBet, allowChange, showPool, noWinners, noWinnersAmount, noBets, noBetsAmount, imageId, presetOutcome, null);
        }
    }
    /**
     * Цена вопроса в категории джопарти: связь карточки колоды со стоимостью в очках.
     * Карточка открывается игроку при выборе вопроса за соответствующее количество очков.
     *
     * @param cardId идентификатор карточки вопроса в колоде
     * @param points цена вопроса в очках (1–1000000)
     */
    public record JeopardyPrice(@NotBlank String cardId, @Min(1) @Max(1000000) int points) {}
    /**
     * Категория джопарти: набор карточек с ценами внутри одной колоды вопросов.
     * Категории отображаются на игровом поле; при публикации цены сортируются по cardId.
     *
     * @param id идентификатор категории
     * @param title название категории (до 200 символов)
     * @param deckId идентификатор колоды с вопросами
     * @param prices список цен вопросов категории
     */
    public record JeopardyCategory(@NotNull UUID id, @NotBlank @Size(max=200) String title, @NotBlank String deckId, @NotNull List<@NotNull @Valid JeopardyPrice> prices) {}
    /**
     * Настройки стадии «Джопарти»: категории с ценами, таймер, штраф за ошибку и режимы
     * ответа и голосования. Компактный конструктор подставляет значения по умолчанию
     * для незаполненных полей: 30 секунд, MANUAL, 100 процентов, HOST, ALL.
     *
     * @param categories список категорий игры
     * @param seconds время на ответ в секундах (1–3600) или null для значения по умолчанию
     * @param wrongPenalty штраф за неправильный ответ (0–1000000) или null
     * @param answerMode режим ответа: MANUAL или CHOICE, по умолчанию MANUAL
     * @param manualBonusPercent бонус за ручной ответ в процентах (100–1000), по умолчанию 100
     * @param selectionMode способ выбора отвечающего: HOST, VOTE или ROUND_ROBIN, по умолчанию HOST
     * @param voteCloseMode кто закрывает голосование: ALL или HOST, по умолчанию ALL
     */
    public record JeopardySettings(@NotNull List<@NotNull @Valid JeopardyCategory> categories,
                                   @Min(1) @Max(3600) Integer seconds,
                                   @Min(0) @Max(1000000) Integer wrongPenalty,
                                   @jakarta.validation.constraints.Pattern(regexp="MANUAL|CHOICE") String answerMode,
                                   @Min(100) @Max(1000) Integer manualBonusPercent,
                                   @jakarta.validation.constraints.Pattern(regexp="HOST|VOTE|ROUND_ROBIN") String selectionMode,
                                   @jakarta.validation.constraints.Pattern(regexp="ALL|HOST") String voteCloseMode) {
        /** Заполняет незаполненные параметры значениями по умолчанию: 30 сек, MANUAL, 100, HOST, ALL. */
        public JeopardySettings { if (seconds == null) seconds = 30; if (answerMode == null) answerMode = "MANUAL"; if (manualBonusPercent == null) manualBonusPercent = 100; if (selectionMode == null) selectionMode = "HOST"; if (voteCloseMode == null) voteCloseMode = "ALL"; }
        /**
         * Совместимый конструктор джопарти только со списком категорий; остальные настройки
         * принимают значения по умолчанию.
         *
         * @param categories список категорий игры
         */
        public JeopardySettings(List<JeopardyCategory> categories) { this(categories, 30, null, null, null, null, null); }
        /**
         * Совместимый конструктор джопарти с таймером и штрафом; режимы ответа и голосования
         * принимают значения по умолчанию.
         *
         * @param categories список категорий игры
         * @param seconds время на ответ в секундах
         * @param wrongPenalty штраф за неправильный ответ
         */
        public JeopardySettings(List<JeopardyCategory> categories, Integer seconds, Integer wrongPenalty) { this(categories, seconds, wrongPenalty, null, null, null, null); }
        /**
         * Совместимый конструктор джопарти с режимами ответа; способ выбора отвечающего
         * и закрытие голосования принимают значения по умолчанию.
         *
         * @param categories список категорий игры
         * @param seconds время на ответ в секундах
         * @param wrongPenalty штраф за неправильный ответ
         * @param answerMode режим ответа: MANUAL или CHOICE
         * @param manualBonusPercent бонус за ручной ответ в процентах
         */
        public JeopardySettings(List<JeopardyCategory> categories, Integer seconds, Integer wrongPenalty, String answerMode, Integer manualBonusPercent) { this(categories, seconds, wrongPenalty, answerMode, manualBonusPercent, null, null); }
    }
    /**
     * Лот аукциона: карточка лота с названием, описанием, наградой победителю и стартовой ценой.
     * Компактный конструктор заменяет null-строки пустыми, чтобы интерфейс не получал null.
     *
     * @param id идентификатор лота
     * @param title название лота (до 200 символов)
     * @param description описание лота (до 5000 символов)
     * @param reward награда победителю (до 2000 символов)
     * @param startPrice стартовая цена торгов (0–1000000000)
     * @param imageId идентификатор картинки лота или null
     */
    public record AuctionLot(@NotNull UUID id, @NotNull @Size(max=200) String title,
                             @NotNull @Size(max=5000) String description, @NotNull @Size(max=2000) String reward,
                             @Min(0) @Max(1000000000) long startPrice, UUID imageId) {
        /**
         * Совместимый конструктор лота без картинки.
         *
         * @param id идентификатор лота
         * @param title название лота
         * @param description описание лота
         * @param reward награда победителю
         * @param startPrice стартовая цена торгов
         */
        public AuctionLot(UUID id, String title, String description, String reward, long startPrice) {
            this(id, title, description, reward, startPrice, null);
        }
        /** Заменяет null-строки названия, описания и награды на пустые. */
        public AuctionLot {
            if (title == null) title = "";
            if (description == null) description = "";
            if (reward == null) reward = "";
        }
    }
    /**
     * Настройки стадии «Аукцион»: таймер, шаг повышения, лоты и правила торгов.
     * closeMode определяет режим закрытия торгов (TIMED — по таймеру, HOST — по команде ведущего);
     * stepType — режим шага ставки (LINEAR или EXPONENTIAL); победителем всегда становится
     * самая высокая принятая ставка. Компактный конструктор подставляет значения по умолчанию:
     * TIMED, LINEAR, HIGHEST_BID, SKIP.
     *
     * @param seconds длительность торгов в секундах (1–3600)
     * @param minimumStep минимальный шаг повышения ставки (1–1000000)
     * @param extensionSeconds окно продления дедлайна в секундах (0–3600)
     * @param closeMode режим закрытия торгов: TIMED или HOST
     * @param stepType режим шага ставки: LINEAR или EXPONENTIAL
     * @param disputeMethod способ разрешения споров: HIGHEST_BID (побеждает наибольшая ставка)
     * @param noBidAction действие при отсутствии ставок: SKIP (пропустить лот)
     * @param lots список лотов аукциона (до 100)
     */
    public record AuctionSettings(@Min(1) @Max(3600) int seconds, @Min(1) @Max(1000000) int minimumStep,
                                  @Min(0) @Max(3600) int extensionSeconds,
                                  @jakarta.validation.constraints.Pattern(regexp="TIMED|HOST") String closeMode,
                                  @jakarta.validation.constraints.Pattern(regexp="LINEAR|EXPONENTIAL") String stepType,
                                  @jakarta.validation.constraints.Pattern(regexp="HIGHEST_BID") String disputeMethod,
                                  @jakarta.validation.constraints.Pattern(regexp="SKIP") String noBidAction,
                                  @NotNull @Size(max=100) List<@NotNull @Valid AuctionLot> lots) {
        /** Подставляет значения по умолчанию: TIMED, LINEAR, HIGHEST_BID, SKIP. */
        public AuctionSettings {
            if (closeMode == null) closeMode = "TIMED";
            if (stepType == null) stepType = "LINEAR";
            if (disputeMethod == null) disputeMethod = "HIGHEST_BID";
            if (noBidAction == null) noBidAction = "SKIP";
        }
        /**
         * Совместимый конструктор аукциона с режимами по умолчанию: TIMED, LINEAR, HIGHEST_BID, SKIP.
         *
         * @param seconds длительность торгов в секундах
         * @param minimumStep минимальный шаг повышения ставки
         * @param extensionSeconds окно продления дедлайна в секундах
         * @param lots список лотов аукциона
         */
        public AuctionSettings(int seconds, int minimumStep, int extensionSeconds, List<AuctionLot> lots) {
            this(seconds, minimumStep, extensionSeconds, "TIMED", "LINEAR", "HIGHEST_BID", "SKIP", lots);
        }
    }
    /**
     * Настройки стадии «Рулетка»: таймер, лимиты ставок и веса с множителями.
     * Веса описывают вероятность выпадения каждого из 37 номеров; множители задают
     * выигрыш по пяти видам ставок: NUMBER, RED, BLACK, EVEN, ODD (в этом порядке).
     * Компактный конструктор убирает нули в хвосте множителей для единообразного вывода.
     *
     * @param seconds время на ставки в секундах (1–3600)
     * @param minBet минимальная ставка (1–1000000)
     * @param maxBet максимальная ставка (1–1000000)
     * @param weights веса 37 номеров (0–1000000), сумма определяет вероятность выпадения
     * @param multipliers множители выигрыша по видам ставок NUMBER, RED, BLACK, EVEN, ODD
     *                    (0–1000, до 2 знаков после запятой), ровно 5 значений
     */
    public record RouletteSettings(@Min(1) @Max(3600) int seconds, @Min(1) @Max(1000000) long minBet,
                                   @Min(1) @Max(1000000) long maxBet,
                                   @NotNull @Size(min=37,max=37) List<@NotNull @Min(0) @Max(1000000) Integer> weights,
                                   @NotNull @Size(min=5,max=5) List<@NotNull @jakarta.validation.constraints.DecimalMin("0") @jakarta.validation.constraints.DecimalMax("1000") @jakarta.validation.constraints.Digits(integer=4,fraction=2) BigDecimal> multipliers) {
        /** Нормализует множители: убирает нули в хвосте дробной части. */
        public RouletteSettings { if (multipliers != null) multipliers = multipliers.stream().map(value -> value == null ? null : value.stripTrailingZeros()).toList(); }
    }
    /**
     * Сектор кейса: один из призов с весом, типом начисления и параметрами выплаты.
     * Тип POINTS использует фиксированную знаковую сумму; тип PERCENT вытаскивает знаковый
     * процент из диапазона [minPercent, maxPercent] от баланса игрока (см. CaseRules).
     *
     * @param id идентификатор сектора
     * @param title название сектора (до 200 символов)
     * @param weight вес сектора при выборе (0–1000000)
     * @param kind тип выплаты: POINTS или PERCENT
     * @param amount фиксированная сумма для POINTS (от -1000000000 до 1000000000)
     * @param minPercent нижняя граница процента для PERCENT (-100–1000) или null
     * @param maxPercent верхняя граница процента для PERCENT (-100–1000) или null
     */
    public record CaseSector(@NotNull UUID id, @NotBlank @Size(max=200) String title,
                             @Min(0) @Max(1000000) int weight,
                             @jakarta.validation.constraints.Pattern(regexp="POINTS|PERCENT") String kind,
                             @Min(-1000000000) @Max(1000000000) Long amount,
                             @Min(-100) @Max(1000) Integer minPercent,
                             @Min(-100) @Max(1000) Integer maxPercent) {}
    /**
     * Настройки стадии «Кейс»: режим запуска и список секторов.
     * launchMode AUTO открывает кейс после общего отсчёта; HOST ждёт команды ведущего.
     * Компактный конструктор подставляет режим AUTO по умолчанию.
     *
     * @param launchMode режим запуска: AUTO или HOST
     * @param sectors список секторов кейса (от 1 до 50)
     */
    public record CaseSettings(@jakarta.validation.constraints.Pattern(regexp="AUTO|HOST") String launchMode,
                               @NotNull @Size(min=1, max=50) List<@NotNull @Valid CaseSector> sectors) {
        /** Подставляет режим AUTO, если он не задан. */
        public CaseSettings { if (launchMode == null) launchMode = "AUTO"; }
    }
    /**
     * Стадия игрового события: один из этапов раунда с настройками своей механики.
     * type определяет стадию (QUIZ, MARKET, JEOPARDY, AUCTION, ROULETTE, CASE); для активной
     * стадии заполняется соответствующий блок настроек, deckId связывает стадию с колодой вопросов.
     * Совместимые конструкторы подставляют null для настроек неиспользуемых стадий.
     *
     * @param id идентификатор стадии
     * @param type тип стадии: QUIZ, MARKET, JEOPARDY, AUCTION, ROULETTE или CASE
     * @param title название стадии (до 200 символов)
     * @param deckId идентификатор колоды вопросов или null
     * @param quiz настройки викторины или null
     * @param market настройки рынка прогнозов или null
     * @param jeopardy настройки джопарти или null
     * @param auction настройки аукциона или null
     * @param roulette настройки рулетки или null
     * @param caseSettings настройки кейса или null
     */
    public record Stage(@NotNull UUID id, @NotBlank String type, @NotBlank @Size(max = 200) String title, String deckId,
                        @Valid QuizSettings quiz, @Valid MarketSettings market, @Valid JeopardySettings jeopardy,
                        @Valid AuctionSettings auction, @Valid RouletteSettings roulette, @Valid CaseSettings caseSettings) {
        /** Стадия без настроек кейса. */
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market, JeopardySettings jeopardy, AuctionSettings auction, RouletteSettings roulette) { this(id, type, title, deckId, quiz, market, jeopardy, auction, roulette, null); }
        /** Стадия без настроек рулетки и кейса. */
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market, JeopardySettings jeopardy, AuctionSettings auction) { this(id, type, title, deckId, quiz, market, jeopardy, auction, null, null); }
        /** Стадия без настроек аукциона, рулетки и кейса. */
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market, JeopardySettings jeopardy) { this(id, type, title, deckId, quiz, market, jeopardy, null, null, null); }
        /** Стадия без настроек джопарти, аукциона, рулетки и кейса. */
        public Stage(UUID id, String type, String title, String deckId, QuizSettings quiz, MarketSettings market) { this(id, type, title, deckId, quiz, market, null, null, null, null); }
        /** Стадия без настроек викторины, рынка, джопарти, аукциона, рулетки и кейса. */
        public Stage(UUID id, String type, String title, String deckId) { this(id, type, title, deckId, null, null, null, null, null, null); }
    }

    /**
     * Настройки динамического баланса: штрафы лидерам и бонусы отстающим по местам,
     * а также режим уменьшения ставок при отставании от лидера. Проценты упорядочены
     * по местам: сначала лучшие места (1–3), затем худшие; reductionEnabled требует
     * непустого leadThresholdPercent. Значения по умолчанию задаёт {@link #defaults()}.
     *
     * @param enabled включён ли динамический баланс
     * @param leaderPenalties проценты штрафа лидерам по местам 1–3 (0–100)
     * @param trailingBonuses проценты бонусов отстающим по местам 1–3 (0–100)
     * @param reductionEnabled включено ли уменьшение ставок при отставании
     * @param leadThresholdPercent порог отставания в процентах (0–1000000000) или null
     * @param reductionFaces количество граней, на которое уменьшается ставка (1–6)
     */
    public record DynamicBalance(boolean enabled,
                                 @NotNull @Size(min=3,max=3) List<@NotNull @Min(0) @Max(100) Integer> leaderPenalties,
                                 @NotNull @Size(min=3,max=3) List<@NotNull @Min(0) @Max(100) Integer> trailingBonuses,
                                 boolean reductionEnabled, @Min(0) @Max(1000000000) Long leadThresholdPercent,
                                 @Min(1) @Max(6) int reductionFaces) {
        /**
         * Возвращает значения динамического баланса по умолчанию: выключен,
         * штрафы [15, 10, 5], бонусы [50, 25, 15], уменьшение выключено, порог null, 1 грань.
         *
         * @return настройки динамического баланса по умолчанию
         */
        public static DynamicBalance defaults() { return new DynamicBalance(false, List.of(15,10,5), List.of(50,25,15), false, null, 1); }
    }

    /**
     * Настройки автоматического перехода между стадиями раунда.
     * Сохраняются в настройках события как auto_advance_enabled/auto_advance_delay;
     * задержка действует в секундах (3–120).
     *
     * @param enabled включён ли автоматический переход
     * @param delay задержка перед переходом в секундах (3–120)
     */
    public record TransitionSettings(boolean enabled, @Min(3) @Max(120) int delay) {}
    /**
     * Запрос сохранения черновика события: заголовок, ревизия для оптимистичной блокировки,
     * стадии, стартовый баланс, настройки перехода и динамического баланса.
     * revision должен совпадать с текущей ревизией события, иначе сохранение отклоняется.
     *
     * @param title заголовок события (до 200 символов)
     * @param revision ожидаемая ревизия события (≥ 0)
     * @param stages список стадий события
     * @param initialBalance стартовый баланс игроков (0–1000000) или null
     * @param transition настройки автоматического перехода или null
     * @param dynamicBalance настройки динамического баланса или null
     */
    public record SaveRequest(@NotBlank @Size(max = 200) String title, @NotNull @PositiveOrZero Long revision,
                              @NotNull List<@NotNull @Valid Stage> stages, @Min(0) @Max(1000000) Integer initialBalance,
                              @Valid TransitionSettings transition, @Valid DynamicBalance dynamicBalance) {
        /** Сохранение без стартового баланса, перехода и динамического баланса. */
        public SaveRequest(String title, Long revision, List<Stage> stages) { this(title, revision, stages, null, null, null); }
        /** Сохранение без перехода и динамического баланса. */
        public SaveRequest(String title, Long revision, List<Stage> stages, Integer initialBalance) { this(title, revision, stages, initialBalance, null, null); }
        /** Сохранение без динамического баланса. */
        public SaveRequest(String title, Long revision, List<Stage> stages, Integer initialBalance, TransitionSettings transition) { this(title, revision, stages, initialBalance, transition, null); }
    }

    /**
     * Запрос публикации черновика в версию: содержит ревизию события,
     * которая должна совпадать с текущей, иначе публикация отклоняется.
     *
     * @param revision ожидаемая ревизия события (положительная)
     */
    public record PublishRequest(@Positive long revision) {}

    /**
     * Черновик события, возвращаемый клиенту: метаданные, стадии и настройки,
     * а также сведения о опубликованной версии (идентификатор, ревизия публикации).
     *
     * @param id идентификатор события
     * @param title заголовок события
     * @param updatedAt момент последнего обновления
     * @param revision текущая ревизия черновика
     * @param stages список стадий события
     * @param publishedVersionId идентификатор опубликованной версии или null
     * @param publishedRevision ревизия публикации или null
     * @param initialBalance стартовый баланс игроков
     * @param transition настройки автоматического перехода
     * @param dynamicBalance настройки динамического баланса
     */
    public record Draft(UUID id, String title, Instant updatedAt, long revision, List<Stage> stages,
                        UUID publishedVersionId, Long publishedRevision, int initialBalance, TransitionSettings transition, DynamicBalance dynamicBalance) {}
}
