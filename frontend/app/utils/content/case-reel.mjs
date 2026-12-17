export const CASE_REEL_WINNER_INDEX = 24
export const CASE_REEL_DURATION_MS = 4200

// Decorative cells never choose the result; the marked cell uses the persisted sector id.
export function caseReelStrip(items, resultId) {
  if (!items.length) return []
  const winner = items.find(item => item.id === resultId)
  return Array.from({ length: 31 }, (_, index) => index === CASE_REEL_WINNER_INDEX && winner ? winner : items[index % items.length])
}

export function caseReelItems(sectors) {
  return sectors.map((sector, index) => ({
    id: sector.id,
    title: sector.title,
    effect: sector.kind === 'POINTS'
      ? `${(sector.amount ?? 0) > 0 ? '+' : ''}${sector.amount ?? 0} баллов`
      : `${sector.minPercent}…${sector.maxPercent}%`,
    spriteIndex: index % 6,
    weight: sector.weight,
  })).filter(item => item.weight > 0)
}
