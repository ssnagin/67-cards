/**
 * UI-состояние перестановки этапов (drag-and-drop): какой этап тянут и на какой
 * наводим. Сам порядок хранит сервер, поэтому здесь только состояния и вызов onReorder —
 * перестановка применяется к самому свежему документу, а не к снимку момента drag.
 */
import { ref } from 'vue'
import type { GameStage } from '~/types/content/game'

/**
 * Composable порядка следования этапов.
 * Возвращает состояние drag-and-drop и действия startDrag/dragOver/endDrag/drop/moveStage.
 */
export function useGameStageOrder(options: {
  getStages: () => GameStage[]
  canDrag: () => boolean
  onReorder: (id: string, targetId: string) => void
}) {
  const dragging = ref<string>()
  const dropTarget = ref<string>()

  /** Начинает перетаскивание этапа; при запрете (canDrag) отменяет сам drag-жест. */
  function startDrag(id: string, event: DragEvent) {
    if (!options.canDrag()) { event.preventDefault(); return }
    dragging.value = id
    if (event.dataTransfer) {
      event.dataTransfer.setData('text/plain', id)
      event.dataTransfer.effectAllowed = 'move'
      // Кастомная drag-картинка — целый ряд списка, а не дефолтная миниатюра иконки.
      const row = (event.currentTarget as HTMLElement).closest('li')
      if (row) event.dataTransfer.setDragImage(row, 20, 20)
    }
  }

  /** Навод на этап-мишень: preventDefault обязателен, иначе браузер не разрешит drop. */
  function dragOver(id: string, event: DragEvent) {
    if (!dragging.value) return
    event.preventDefault()
    // Подсветка цели не нужна, если наводим на сам перетаскиваемый этап.
    dropTarget.value = dragging.value === id ? undefined : id
  }

  /** Сбрасывает состояние перетаскивания (отмена, drop или принудительный сброс). */
  function endDrag() {
    dragging.value = undefined
    dropTarget.value = undefined
  }

  /** Завершает перетаскивание: перестановка выполняется вставкой на позицию цели (moveItem-семантика). */
  function drop(id: string, event: DragEvent) {
    if (!dragging.value) return
    event.preventDefault()
    const fromId = dragging.value
    endDrag()
    if (fromId !== id) options.onReorder(fromId, id)
  }

  /**
   * Перемещение этапа на позицию другого (клавиатурная/кнопочная альтернатива drag):
   * проверяет, что оба этапа действительно в списке, и отдаёт перестановку на сохранение.
   */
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
