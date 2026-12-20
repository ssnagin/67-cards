import { ref } from 'vue'
import type { GameStage } from '~/types/content/game'

export function useGameStageOrder(options: {
  getStages: () => GameStage[]
  canDrag: () => boolean
  onReorder: (id: string, targetId: string) => void
}) {
  const dragging = ref<string>()
  const dropTarget = ref<string>()

  function startDrag(id: string, event: DragEvent) {
    if (!options.canDrag()) { event.preventDefault(); return }
    dragging.value = id
    if (event.dataTransfer) {
      event.dataTransfer.setData('text/plain', id)
      event.dataTransfer.effectAllowed = 'move'
      const row = (event.currentTarget as HTMLElement).closest('li')
      if (row) event.dataTransfer.setDragImage(row, 20, 20)
    }
  }

  function dragOver(id: string, event: DragEvent) {
    if (!dragging.value) return
    event.preventDefault()
    dropTarget.value = dragging.value === id ? undefined : id
  }

  function endDrag() {
    dragging.value = undefined
    dropTarget.value = undefined
  }

  function drop(id: string, event: DragEvent) {
    if (!dragging.value) return
    event.preventDefault()
    const fromId = dragging.value
    endDrag()
    if (fromId !== id) options.onReorder(fromId, id)
  }

  function moveStage(id: string, targetId?: string) {
    if (!targetId || id === targetId) return
    const stages = options.getStages()
    const from = stages.findIndex(stage => stage.id === id)
    const to = stages.findIndex(stage => stage.id === targetId)
    if (from < 0 || to < 0) return
    options.onReorder(id, targetId)
  }

  return { dragging, dropTarget, startDrag, dragOver, endDrag, drop, moveStage }
}
