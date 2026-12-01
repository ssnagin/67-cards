import { parseCardLine } from './notebook.mjs'
import { ANSWER_MARK } from './outline.mjs'
import type { Card, CardSide } from '~/types/content/card'

// Нормализация legacy-карточек: старые карточки могли хранить ответ прямо в `front`
// через стрелку `->`/`→` при пустом `back`. Конвертируем в разделённые стороны.
// Применяется лениво при чтении, НЕ разовым скриптом по базе.

export function sideText(side?: CardSide): string {
  return side?.blocks?.find(block => block?.type === 'text')?.content ?? ''
}

function sideWithText(side: CardSide | undefined, value: string): CardSide {
  const blocks = [...(side?.blocks ?? [])]
  const i = blocks.findIndex(block => block?.type === 'text')
  if (i < 0) {
    if (value) blocks.push({ type: 'text', content: value })
  } else {
    blocks[i] = { ...blocks[i]!, content: value }
  }
  return { blocks }
}

// Возвращает { card, readOnly }.
// readOnly=true — карточка «ambiguous» (стрелка в front при уже непустом back) — её нельзя
// редактировать, чтобы не потерять данные.
export function normalizeCard(card: Card): { card: Card; readOnly: boolean } {
  const frontText = sideText(card.front)
  const backHasContent = (card.back?.blocks ?? []).some(block => block && (block.type !== 'text' || Boolean(block.content)))

  if (backHasContent) {
    // Уже разделена. Защитно снимаем маркер ответа textarea, если он вдруг затесался в текст.
    if (frontText.startsWith(ANSWER_MARK) || frontText.startsWith('↳ ')) {
      const cleaned = frontText.replace(new RegExp(`^(${ANSWER_MARK}|↳ )`, 'u'), '')
      return { card: { ...card, front: sideWithText(card.front, cleaned) }, readOnly: false }
    }
    return { card, readOnly: false }
  }

  if (!/(?:->|→)/.test(frontText)) return { card, readOnly: false }

  const [question, answer] = parseCardLine(frontText)
  if (question.trim() && answer.trim()) {
    return {
      card: {
        ...card,
        front: sideWithText(card.front, question),
        back: sideWithText(card.back, answer),
      },
      readOnly: false,
    }
  }

  // Стрелка есть, но не удалось разделить однозначно — не трогаем, только просмотр.
  return { card, readOnly: true }
}

const KNOWN_BLOCK_TYPES = new Set(['text', 'list', 'table', 'image', 'richText'])

// Карточка редактируема, только если все её блоки можно lossless отобразить и отредактировать.
// Любой неизвестный тип или malformed table/list → карточка read-only (защита от потери данных).
export function isSupportedCard(card: Card): boolean {
  const checkSide = (side?: CardSide): boolean => (side?.blocks ?? []).every(block => {
    if (!block) return true
    if (!KNOWN_BLOCK_TYPES.has(block.type)) return false
    if (block.type === 'richText') {
      // richText должен содержать ProseMirror-документ в data.doc.
      const data = block.data as { doc?: unknown } | undefined
      return !!data && !!data.doc && typeof data.doc === 'object'
    }
    if (block.type === 'table') {
      const rows = (block.data as { rows?: unknown } | undefined)?.rows
      return Array.isArray(rows) && rows.every(row => Array.isArray(row) && row.every(cell => typeof cell === 'string'))
    }
    if (block.type === 'list') {
      const items = (block.data as { items?: unknown } | undefined)?.items
      return Array.isArray(items) && items.every(item => typeof item === 'string')
    }
    return true
  })
  return checkSide(card.front) && checkSide(card.back)
}
