// Безопасное перемещение элемента: исходный массив не мутируется, неверные индексы — no-op.
export function moveItem<T>(items: readonly T[], from: number, to: number): T[] {
  const next = [...items]
  if (from < 0 || from >= next.length || to < 0 || to >= next.length || from === to) return next
  const [moved] = next.splice(from, 1)
  if (moved !== undefined) next.splice(to, 0, moved)
  return next
}

export function moveItemBy<T>(items: readonly T[], index: number, direction: number): T[] {
  return moveItem(items, index, index + direction)
}
