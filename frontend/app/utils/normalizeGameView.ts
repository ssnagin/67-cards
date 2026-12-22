import type { GameView, MarketStats } from './apiEndpoints'

/** Формат ответа игрового API: поля этапа существуют только внутри активного раунда. */
export type PlayViewResponse = {
  status: string
  scores: GameView['scores']
  serverNow: string
  availableBalance: number | null
  leaderDraw: GameView['leaderDraw']
  round: null | {
    id: string
    phase: string
    type: string
    stageTitle: string
    opensAt: string | null
    deadline: string | null
    stage: { image: GameView['image']; question?: unknown; options?: GameView['options'];
      correctOption?: number | null; chosenOption?: number | null; answerRule?: GameView['answerRule'];
      correctOptions?: number[]; chosenOptions?: number[]; betA?: number; betB?: number;
      betRevisionA?: number; betRevisionB?: number; pool?: number | null; allowChange?: boolean;
      minBet?: number; maxBet?: number; marketStats?: MarketStats | null;
      presetOutcomeEnabled?: boolean; marketVideoAvailable?: boolean;
      marketVideoStarted?: boolean; marketVideoId?: string | null }
  }
}

/**
 * Временный адаптер экранов: сервер отдаёт вложенный ролевой снимок, а существующие
 * компоненты продолжают работать с GameView. Вызывать только для игровых команд
 * и опроса; ответы отдельных режимов (аукцион, кейс, рулетка) не преобразовывать.
 *
 * @param response ответ игрового API
 * @returns модель для существующих экранов
 */
export function normalizeGameView(response: PlayViewResponse): GameView {
  const round = response.round
  const stage = round?.stage
  return {
    status: response.status, scores: response.scores, serverNow: response.serverNow,
    availableBalance: response.availableBalance, leaderDraw: response.leaderDraw,
    roundId: round?.id ?? null, phase: round?.phase ?? null, type: round?.type ?? null,
    stageTitle: round?.stageTitle ?? null, opensAt: round?.opensAt ?? null,
    deadline: round?.deadline ?? null, question: stage?.question ?? null,
    options: stage?.options ?? [], correctOption: stage?.correctOption ?? null,
    chosenOption: stage?.chosenOption ?? null, answerRule: stage?.answerRule ?? null,
    correctOptions: stage?.correctOptions ?? [], chosenOptions: stage?.chosenOptions ?? [],
    betA: stage?.betA ?? 0, betB: stage?.betB ?? 0,
    betRevisionA: stage?.betRevisionA ?? 0, betRevisionB: stage?.betRevisionB ?? 0,
    pool: stage?.pool ?? null, allowChange: stage?.allowChange ?? false,
    minBet: stage?.minBet ?? 0, maxBet: stage?.maxBet ?? 0,
    marketStats: stage?.marketStats ?? null,
    presetOutcomeEnabled: stage?.presetOutcomeEnabled ?? false,
    marketVideoAvailable: stage?.marketVideoAvailable ?? false,
    marketVideoStarted: stage?.marketVideoStarted ?? false,
    marketVideoId: stage?.marketVideoId ?? null, image: stage?.image ?? null,
  }
}
