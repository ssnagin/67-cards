import type { AuthResponse, LoginData, UserResponse, RegisterData, StatusResponse } from "~/types/user/auth/userAuth"
import type { Deck, DeckPage, CreateDeckPayload } from "~/types/content/deck"
import type { Card } from "~/types/content/card"
import type { GameDraft, SaveGame } from '../types/content/game'

type HttpMethod = 'GET' | 'POST' | 'PUT' | 'DELETE' | 'PATCH'

/** Описание endpoint-а: путь, метод и типы запроса/ответа для вывода типов. */
export interface EndpointConfig<Req = undefined, Res = undefined> {
  path: string
  method: HttpMethod
  /** Помечает ответы с вложенным игровым снимком для адаптера экранов. */
  gameView?: boolean

  // Эти поля нужны исключительно для TypeScript, физически в JS они будут undefined
  _req?: Req
  _res?: Res
}

/** Категория карточек внутри колоды. */
export type DeckCategory = { id: string; deckId: string; title: string; position: number }
/** Участник лобби. */
export type LobbyPlayer = { id: string; name: string; avatar?: string | null }
/** Состояние лобби для игрока/ведущего. */
export type LobbySession = { id: string; players: LobbyPlayer[]; status: string }
/** Лобби ведущего с кодом приглашения и inviteId. */
export type HostLobbySession = LobbySession & { code: string; inviteId: string }
/** Краткая информация об активном лобби ведущего. */
export type ActiveLobby = { id: string; title: string; code: string; playerCount: number }
/** Ответ на вход в лобби: сессия, id игрока и его токен. */
export type JoinLobbyResponse = { session: LobbySession; playerId: string; token: string }
/** Результат розыгрыша динамического баланса для лидера. */
export type LeaderDraw = { playerId: string; playerName: string; playerAvatar?: string | null; face: number; sides: number; applied: boolean; balanceBefore: number; balanceAfter: number }
/** Статистика ставок рынка прогнозов. */
export type MarketStats = { playersA: number; playersB: number; amountA: number; amountB: number; visibleToPlayers: boolean }
/** Ролевое состояние текущего раунда игры. */
export type GameView = { answerRule?: 'ANY' | 'ALL' | null; correctOptions?: number[]; chosenOptions?: number[]; leaderDraw?: LeaderDraw | null; status: string; roundId: string | null; phase: string | null; type: string | null; stageTitle: string | null; question: unknown; options: { position: number; text: string }[]; opensAt: string | null; deadline: string | null; serverNow: string; correctOption: number | null; chosenOption: number | null; betA: number; betB: number; betRevisionA: number; betRevisionB: number; availableBalance: number | null; pool: number | null; marketStats?: MarketStats | null; presetOutcomeEnabled?: boolean; marketVideoAvailable?: boolean; marketVideoStarted?: boolean; marketVideoId?: string | null; allowChange: boolean; minBet: number; maxBet: number; scores: { id: string; name: string; avatar?: string | null; balance: number; change: number }[]; image?: { id: string; scope: string } | null }
/** Ставка игрока на аукционе. */
export type AuctionBidView = { id: string; playerId: string; playerName: string; playerAvatar?: string | null; amount: number; acceptedAt: string }
/** Состояние раунда аукциона для экрана. */
export type AuctionView = { roundId: string; phase: string; lot: { id: string; title: string; description: string; reward: string; startPrice: number; imageId: string | null }; currentBid: number | null; leaderId: string | null; leaderName: string | null; leaderAvatar?: string | null; minimumBid: number; opensAt: string | null; deadline: string | null; closeMode: 'TIMED' | 'HOST'; winnerId: string | null; winnerName: string | null; winnerAvatar?: string | null; winningBid: number | null; viewerId: string | null; myBid: number | null; balance: number | null; bids: AuctionBidView[]; serverNow: string }

/** Ручная корректировка баланса игрока ведущим. */
export type ScoreAdjustment = { id: string; playerId: string; playerName: string; playerAvatar?: string | null; authorId: number; amount: number; reason: string; createdAt: string }

/** Состояние раунда рулетки для экрана. */
export type RouletteView = { roundId: string; phase: string; result: number | null; minBet: number; maxBet: number; availableBalance: number | null; change: number | null; bets: { id: string; kind: string; number: number | null; amount: number }[]; deadline: string; serverNow: string }
/** Состояние раунда «Своей игры» для экрана. */
export type JeopardyView = { roundId: string; phase: string; categories: { id: string; title: string; questions: { id: string; points: number; played: boolean }[] }[]; correctOption?: number | null; correctOptions?: number[]; respondentId: string | null; respondentName: string | null; respondentAvatar?: string | null; answer: unknown; correct: boolean | null; answerMode: 'MANUAL' | 'CHOICE'; canAnswer: boolean; selectionMode: 'HOST' | 'VOTE' | 'ROUND_ROBIN'; voteCloseMode: 'ALL' | 'HOST'; selectorId: string | null; selectorName: string | null; selectorAvatar?: string | null; myVote: string | null; votes: number; voters: number; canSelect: boolean }
/** Сектор колеса кейса. */
export type CaseSectorView = { id: string; title: string; weight: number; kind: 'POINTS' | 'PERCENT'; amount: number | null; minPercent: number | null; maxPercent: number | null }
/** Результат прокрута кейса для игрока. */
export type CaseResultView = { playerId: string; playerName: string; playerAvatar?: string | null; sectorId: string; sectorTitle: string; kind: 'POINTS' | 'PERCENT'; amount: number | null; minPercent: number | null; maxPercent: number | null; percent: number | null; baseAmount: number; change: number; balance: number }
/** Состояние раунда кейса для экрана. */
export type CaseView = { roundId: string; phase: string; launchMode: 'AUTO' | 'HOST'; stageTitle: string; sectors: CaseSectorView[]; results: CaseResultView[]; myResult: CaseResultView | null; opensAt: string; serverNow: string }

/** Реестр всех endpoint-ов API, сгруппированных по доменам. */
export const apiEndpoints = {
    sessions: {
        roulette: (id: string) => ({ path: `/api/sessions/${id}/game/roulette`, method: 'GET' } as EndpointConfig<undefined, RouletteView>),
        case: (id: string) => ({ path: `/api/sessions/${id}/game/case`, method: 'GET' } as EndpointConfig<undefined, CaseView>),
        caseSpin: (id: string) => ({ path: `/api/sessions/${id}/game/case/spin`, method: 'POST' } as EndpointConfig<{ roundId: string }, CaseView>),
        auction: (id: string) => ({ path: `/api/sessions/${id}/game/auction`, method: 'GET' } as EndpointConfig<undefined, AuctionView>),
        auctionClose: (id: string) => ({ path: `/api/sessions/${id}/game/auction/close`, method: 'POST' } as EndpointConfig<{ roundId: string }, AuctionView>),
        join: { path: '/api/sessions/join', method: 'POST' } as EndpointConfig<{ code: string; inviteId?: string; avatar?: string }, JoinLobbyResponse>,
        open: (eventId: string) => ({ path: `/api/events/${eventId}/sessions`, method: 'POST' } as EndpointConfig<undefined, HostLobbySession>),
        get: (id: string) => ({ path: `/api/sessions/${id}`, method: 'GET' } as EndpointConfig<undefined, HostLobbySession>),
        active: { path: '/api/sessions/active', method: 'GET' } as EndpointConfig<undefined, ActiveLobby[]>,
        autoAdvance: (id: string) => ({ path: `/api/sessions/${id}/auto-advance`, method: 'GET' } as EndpointConfig<undefined, { seconds: number | null; delay: number }>),
        setAutoAdvance: (id: string) => ({ path: `/api/sessions/${id}/auto-advance`, method: 'PUT' } as EndpointConfig<{ seconds: number | null; delay: number }, { seconds: number | null; delay: number }>),
        close: (id: string) => ({ path: `/api/sessions/${id}/close`, method: 'POST' } as EndpointConfig<undefined, HostLobbySession>),
        kick: (id: string, playerId: string) => ({ path: `/api/sessions/${id}/players/${playerId}/kick`, method: 'POST' } as EndpointConfig<undefined, HostLobbySession>),
        game: (id: string) => ({ path: `/api/sessions/${id}/game`, method: 'GET', gameView: true } as EndpointConfig<undefined, GameView>),
        displayJeopardy: (id: string) => ({ path: `/api/sessions/${id}/display/jeopardy`, method: 'GET' } as EndpointConfig<undefined, JeopardyView>),
        jeopardy: (id: string) => ({ path: `/api/sessions/${id}/game/jeopardy`, method: 'GET' } as EndpointConfig<undefined, JeopardyView>),
        jeopardySelect: (id: string) => ({ path: `/api/sessions/${id}/game/jeopardy/select`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string; questionId: string }, GameView>),
        jeopardyCloseVote: (id: string) => ({ path: `/api/sessions/${id}/game/jeopardy/close-vote`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string }, GameView>),
        jeopardyJudge: (id: string) => ({ path: `/api/sessions/${id}/game/jeopardy/judge`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string; correct: boolean; respondentId?: string | null }, GameView>),
        adjustments: (id: string) => ({ path: `/api/sessions/${id}/game/adjustments`, method: 'GET' } as EndpointConfig<undefined, ScoreAdjustment[]>),
        adjust: (id: string) => ({ path: `/api/sessions/${id}/game/adjustments`, method: 'POST', gameView: true } as EndpointConfig<{ commandId: string; playerId: string; amount: number; reason: string }, GameView>),
        start: (id: string) => ({ path: `/api/sessions/${id}/game/start`, method: 'POST', gameView: true } as EndpointConfig<undefined, GameView>),
        next: (id: string) => ({ path: `/api/sessions/${id}/game/next`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string }, GameView>),
        closeRound: (id: string) => ({ path: `/api/sessions/${id}/game/close-round`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string }, GameView>),
        resolve: (id: string) => ({ path: `/api/sessions/${id}/game/resolve`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string; option: number }, GameView>),
        revealPreset: (id: string) => ({ path: `/api/sessions/${id}/game/reveal-preset`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string }, GameView>),
        startMarketVideo: (id: string) => ({ path: `/api/sessions/${id}/game/market/video/start`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string }, GameView>),
        finishMarketVideo: (id: string) => ({ path: `/api/sessions/${id}/game/market/video/finished`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string }, GameView>),
        skipMarketVideo: (id: string) => ({ path: `/api/sessions/${id}/game/market/video/skip`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string }, GameView>),
    },
    lobby: {
        roulette: (id: string) => ({ path: `/api/lobby/${id}/game/roulette`, method: 'GET' } as EndpointConfig<undefined, RouletteView>),
        case: (id: string) => ({ path: `/api/lobby/${id}/game/case`, method: 'GET' } as EndpointConfig<undefined, CaseView>),
        rouletteBet: (id: string) => ({ path: `/api/lobby/${id}/game/roulette/bet`, method: 'POST' } as EndpointConfig<{ roundId: string; commandId: string; kind: string; number: number | null; amount: number }, RouletteView>),
        auction: (id: string) => ({ path: `/api/lobby/${id}/game/auction`, method: 'GET' } as EndpointConfig<undefined, AuctionView>),
        auctionBid: (id: string) => ({ path: `/api/lobby/${id}/game/auction/bid`, method: 'POST' } as EndpointConfig<{ roundId: string; commandId: string; amount: number }, AuctionView>),
        join: { path: '/api/lobby/join', method: 'POST' } as EndpointConfig<{ code: string; name: string; inviteId?: string; avatar?: string }, JoinLobbyResponse>,
        get: (id: string) => ({ path: `/api/lobby/${id}`, method: 'GET' } as EndpointConfig<undefined, LobbySession>),
        leave: (id: string) => ({ path: `/api/lobby/${id}/leave`, method: 'POST' } as EndpointConfig<undefined, void>),
        game: (id: string) => ({ path: `/api/lobby/${id}/game`, method: 'GET', gameView: true } as EndpointConfig<undefined, GameView>),
        jeopardy: (id: string) => ({ path: `/api/lobby/${id}/game/jeopardy`, method: 'GET' } as EndpointConfig<undefined, JeopardyView>),
        jeopardySelect: (id: string) => ({ path: `/api/lobby/${id}/game/jeopardy/select`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string; questionId: string }, GameView>),
        jeopardyReady: (id: string) => ({ path: `/api/lobby/${id}/game/jeopardy/ready`, method: 'POST' } as EndpointConfig<{ roundId: string }, { position: number }>),
        jeopardyAnswer: (id: string) => ({ path: `/api/lobby/${id}/game/jeopardy/answer`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string; option?: number; options?: number[] }, GameView>),
        answer: (id: string) => ({ path: `/api/lobby/${id}/game/answer`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string; option?: number; options?: number[] }, GameView>),
        bet: (id: string) => ({ path: `/api/lobby/${id}/game/bet`, method: 'POST', gameView: true } as EndpointConfig<{ roundId: string; outcome: number; amount: number; expectedRevision: number }, GameView>),
    },
    events: {
        delete: (id: string) => ({ path: `/api/events/${id}`, method: 'DELETE' } as EndpointConfig<undefined, void>),
        list: { path: '/api/events', method: 'GET' } as EndpointConfig<undefined, GameDraft[]>,
        get: (id: string) => ({ path: `/api/events/${id}`, method: 'GET' } as EndpointConfig<undefined, GameDraft>),
        save: (id: string) => ({ path: `/api/events/${id}`, method: 'PUT' } as EndpointConfig<SaveGame, GameDraft>),
        publish: (id: string) => ({ path: `/api/events/${id}/publish`, method: 'POST' } as EndpointConfig<{ revision: number }, GameDraft>),
    },
    users: {
        me: {
            path: '/api/users/me',
            method: 'GET'
        } as EndpointConfig<undefined, UserResponse>
        ,update: { path: '/api/users/me', method: 'PATCH' } as EndpointConfig<{ username?: string; description?: string; email?: string; password?: string; currentPassword?: string }, UserResponse>
    },
    decks: {
        get: (id: string) => ({ path: `/api/decks/${id}`, method: 'GET' } as EndpointConfig<undefined, Deck>),
        update: (id: string) => ({ path: `/api/decks/${id}/title`, method: 'PATCH' } as EndpointConfig<{ title: string }, Deck>),
        updateDetails: (id: string) => ({ path: `/api/decks/${id}`, method: 'PUT' } as EndpointConfig<{ title: string; description: string | null; isPublic: boolean }, Deck>),
        gameMode: (id: string) => ({ path: `/api/decks/${id}/game-mode`, method: 'PATCH' } as EndpointConfig<{ title: string; type: 'QUIZ' | 'JEOPARDY' }, Deck>),
        list: {
            path: '/api/decks',
            method: 'GET'
        } as EndpointConfig<undefined, DeckPage>,
        create: {
            path: '/api/decks',
            method: 'POST'
        } as EndpointConfig<CreateDeckPayload, Deck>
    },
    auth: {
        // В дженерики <Req, Res> передаем созданные выше интерфейсы
        login: {
            path: '/api/auth/login',
            method: 'POST',
        } as EndpointConfig<LoginData, AuthResponse>,

        register: {
            path: '/api/auth/register',
            method: 'POST'
        } as EndpointConfig<RegisterData, StatusResponse>,
        refresh: { path: '/api/auth/refresh', method: 'POST' } as EndpointConfig<{ refreshToken: string }, AuthResponse>,
        logout: { path: '/api/auth/logout', method: 'POST' } as EndpointConfig<{ refreshToken?: string | null }, void>,
    },
    categories: (deckId: string) => ({
        list: { path: `/api/decks/${deckId}/categories`, method: 'GET' } as EndpointConfig<undefined, DeckCategory[]>,
        create: { path: `/api/decks/${deckId}/categories`, method: 'POST' } as EndpointConfig<{ title: string }, DeckCategory>,
        rename: (id: string) => ({ path: `/api/decks/${deckId}/categories/${id}`, method: 'PUT' } as EndpointConfig<{ title: string }, DeckCategory>),
        reorder: { path: `/api/decks/${deckId}/categories/order`, method: 'PUT' } as EndpointConfig<{ ids: string[] }, DeckCategory[]>,
        delete: (id: string) => ({ path: `/api/decks/${deckId}/categories/${id}`, method: 'DELETE' } as EndpointConfig<undefined, void>),
    }),
    cards: (deckId: string) => ({
        list: {
            path: `/api/decks/${deckId}/cards`,
            method: 'GET'
        } as EndpointConfig<undefined,Card[]>,
        create:{
            path: `/api/decks/${deckId}/cards`,
            method: 'POST'
        } as EndpointConfig<Card,Card>,
        createBatch: { path: `/api/decks/${deckId}/cards/batch`, method: 'POST' } as EndpointConfig<{ cards: Partial<Card>[] }, Card[]>,
        get: (cardId:string) =>({
            path: `/api/decks/${deckId}/cards/${cardId}`,
            method: 'GET'
        }as EndpointConfig<undefined,Card>
        ) ,
        update: (cardId:string) =>({
            path: `/api/decks/${deckId}/cards/${cardId}`,
            method: 'PUT'
        }as EndpointConfig<Card,Card>) ,
        delete: (cardId:string)=>({
            path: `/api/decks/${deckId}/cards/${cardId}`,
            method: 'DELETE'
        }as EndpointConfig<undefined,void>) 
    }),

    

} as const
