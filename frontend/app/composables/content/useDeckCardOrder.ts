import type { Ref } from 'vue'
import type { Card } from '~/types/content/card'

export function useDeckCardOrder({
  cards, update, list, canDrag, flushActiveCard, showToast,
}: {
  cards: Ref<Card[]>
  update: (cardId: string, card: Card) => Promise<Card>
  list: () => Promise<unknown>
  canDrag: (cardId: string) => boolean
  flushActiveCard: () => Promise<boolean>
  showToast: (message: string) => void
}) {
  const draggingId = ref<string | null>(null)
  const dragOverId = ref<string | null>(null)
  const reordering = ref(false)

  // Перемещает карточку и персистит новый порядок (position = индекс).
  async function reorderCard(from: number, to: number) {
    if (reordering.value) return
    reordering.value = true
    if (!(await flushActiveCard())) {
      reordering.value = false
      showToast('Не удалось сохранить текущую карточку.')
      return
    }
    const next = [...cards.value]
    const [moved] = next.splice(from, 1)
    if (!moved) { reordering.value = false; return }
    next.splice(to, 0, moved)
    cards.value = next.map((card, index) => ({ ...card, position: index }))
    // Сохраняем позиции всех карточек, включая старые записи без позиции.
    try {
      for (const [index, card] of next.entries()) {
        await update(card.id, { ...card, position: index })
      }
      await list()
    } catch {
      showToast('Не удалось сохранить порядок карточек.')
      try { await list() } catch { showToast('Не удалось обновить список карточек.') }
    } finally {
      reordering.value = false
    }
  }

  function onCardDragStart(cardId: string, event: DragEvent) {
    if (reordering.value || !canDrag(cardId)) { event.preventDefault(); return }
    draggingId.value = cardId
    event.dataTransfer?.setData('text/plain', cardId)
    if (event.dataTransfer) {
      event.dataTransfer.effectAllowed = 'move'
      // В браузере за курсором следует вся карточка, а не только ручка.
      const cardElement = (event.currentTarget as HTMLElement).closest('li')
      if (cardElement) event.dataTransfer.setDragImage(cardElement, 24, 24)
    }
  }

  function onCardDragOver(cardId: string, event: DragEvent) {
    if (!draggingId.value || draggingId.value === cardId) return
    event.preventDefault()
    if (event.dataTransfer) event.dataTransfer.dropEffect = 'move'
    dragOverId.value = cardId
  }

  async function onCardDrop(targetId: string, event: DragEvent) {
    const fromId = draggingId.value
    if (!fromId) return
    event.preventDefault()
    draggingId.value = null
    dragOverId.value = null
    if (fromId === targetId) return
    const from = cards.value.findIndex(c => c.id === fromId)
    const to = cards.value.findIndex(c => c.id === targetId)
    if (from < 0 || to < 0) return
    await reorderCard(from, to)
  }

  function onCardDragEnd() {
    draggingId.value = null
    dragOverId.value = null
  }

  return {
    draggingId,
    dragOverId,
    reorderCard,
    onCardDragStart,
    onCardDragOver,
    onCardDrop,
    onCardDragEnd,
  }
}
