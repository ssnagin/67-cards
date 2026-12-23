import type { JSONContent } from '@tiptap/core'
import type { ContentBlock, Card, CardSide, RichTextData } from '~/types/content/card'

// Конвертеры между legacy-блоками (markdown text/list/table) и ProseMirror JSON-документом,
// который хранит Tiptap. Ленивая миграция: старые карточки (front/back) превращаются в ОДИН
// richText-блок в front с особым узлом-разделителем «Ответ» внутри документа. Бэкенд не меняется.

// Имя узла-разделителя (вопрос | ответ). Используем проверенный узел horizontalRule
// из StarterKit вместо кастомного — он гарантированно не ломает схему документа.
/** Тип узла-разделителя вопроса и ответа в richText-документе. */
export const ANSWER_DIVIDER = 'horizontalRule'

// --- helpers над JSONContent ---

/** Возвращает эталонный пустой документ с вопросом, разделителем и ответом. */
export function emptyDoc(): JSONContent {
  return {
    type: 'doc',
    content: [
      { type: 'paragraph' },
      { type: ANSWER_DIVIDER },
      { type: 'paragraph' },
    ],
  }
}

function text(value: string, marks: JSONContent['marks'] = []): JSONContent {
  return { type: 'text', text: value, ...(marks && marks.length ? { marks } : {}) }
}

function paragraph(content: JSONContent[] = []): JSONContent {
  // Пустой абзац `{ type: 'paragraph' }` валиден и inline-capable для ProseMirror
  // (Fragment.fromJSON(undefined) → Fragment.empty). Явный `content: []` тоже валиден,
  // но `editor.getJSON()` для пустого абзаца возвращает `{ type: 'paragraph' }` БЕЗ поля
  // `content`. Чтобы результат карточки не отличался от того, что вернёт Tiptap (и не
  // вызывал лишний setContent при первом сохранении), опускаем пустой массив.
  return content.length ? { type: 'paragraph', content } : { type: 'paragraph' }
}

function divider(): JSONContent {
  return { type: ANSWER_DIVIDER }
}

// --- inline markdown → текст с marks (bold/italic/link) ---

interface InlineToken { type: 'text' | 'bold' | 'italic' | 'link'; text: string; href?: string }

function parseInline(source: string): InlineToken[] {
  const tokens: InlineToken[] = []
  const re = /(\*\*[^*]+\*\*)|(\*[^*]+\*)|(\[[^\]]+\]\([^)]+\))/g
  let last = 0
  let match: RegExpExecArray | null
  while ((match = re.exec(source))) {
    if (match.index > last) tokens.push({ type: 'text', text: source.slice(last, match.index) })
    const raw = match[0]!
    if (match[1]) tokens.push({ type: 'bold', text: raw.slice(2, -2) })
    else if (match[2]) tokens.push({ type: 'italic', text: raw.slice(1, -1) })
    else if (match[3]) {
      const m = raw.match(/^\[([^\]]+)\]\(([^)]+)\)$/)!
      tokens.push({ type: 'link', text: m[1]!, href: m[2]! })
    }
    last = match.index + raw.length
  }
  if (last < source.length) tokens.push({ type: 'text', text: source.slice(last) })
  return tokens
}

function inlineNodes(source: string): JSONContent[] {
  return parseInline(source).map(token => {
    if (token.type === 'bold') return text(token.text, [{ type: 'bold' }])
    if (token.type === 'italic') return text(token.text, [{ type: 'italic' }])
    if (token.type === 'link') return text(token.text, [{ type: 'link', attrs: { href: token.href ?? '', target: '_blank' } }])
    return text(token.text)
  })
}

// --- legacy блоки → ProseMirror-узлы ---

function legacyBlockToNodes(block: ContentBlock | undefined | null): JSONContent[] {
  if (!block) return []
  if (block.type === 'text') {
    const value = block.content ?? ''
    if (!value) return []
    return value.split('\n').map(line => paragraph(inlineNodes(line)))
  }
  if (block.type === 'list') {
    const data = block.data as { items?: unknown; ordered?: unknown } | undefined
    const items = Array.isArray(data?.items) ? (data.items as string[]) : []
    const ordered = data?.ordered === true
    if (!items.length) return []
    return [{
      type: ordered ? 'orderedList' : 'bulletList',
      content: items.map(item => ({ type: 'listItem', content: [paragraph(inlineNodes(item))] })),
    }]
  }
  if (block.type === 'table') {
    const data = block.data as { rows?: unknown } | undefined
    const rows = Array.isArray(data?.rows) ? (data.rows as string[][]) : []
    if (!rows.length) return []
    return [{
      type: 'table',
      content: rows.map(row => ({
        type: 'tableRow',
        content: row.map(cell => ({ type: 'tableCell', content: [paragraph(inlineNodes(cell))] })),
      })),
    }]
  }
  return []
}

// Сторона → набор узлов (без разделителя). Используется при сборке единого документа.
function sideNodes(side: CardSide | undefined): JSONContent[] {
  const nodes: JSONContent[] = []
  for (const block of side?.blocks ?? []) nodes.push(...legacyBlockToNodes(block))
  return nodes
}

// --- карточка ↔ единый документ ---

// Нормализация doc: заменяем устаревший кастомный узел `answerDivider` (от предыдущих
// версий) на проверенный `horizontalRule`, иначе Tiptap падает на «Unknown node type».
function normalizeDoc(node: JSONContent): JSONContent {
  const next: JSONContent = { ...node }
  if (next.type === 'answerDivider') next.type = 'horizontalRule'
  if (Array.isArray(next.content)) next.content = next.content.map(normalizeDoc)
  return next
}

// Блок — «текстовый» узел, в который ProseMirror может поставить курсор (inline-capable).
// Это параграф, заголовок, элемент списка и т.п. Разделитель (horizontalRule) и таблица
// таковыми не являются, но их нельзя оставлять единственными/крайними в документе.
const INLINE_BLOCK_TYPES = new Set(['paragraph', 'heading', 'listItem', 'bulletList', 'orderedList', 'blockquote', 'codeBlock', 'taskList', 'taskItem', 'details', 'detailsContent'])

// Гарантия валидности документа: у doc всегда есть `content`, среди него есть хотя бы
// один блок с inline-содержимым (куда можно поставить курсор), и документ не начинается
// и не заканчивается атомарным разделителем. Это защита от сохранённых ранее «битых»
// `data.doc` (например `{ type: 'doc' }` без content, или doc с одним разделителем без
// параграфов) — без неё Tiptap создаёт документ без inline-позиции на краях, и ошибка
// «TextSelection endpoint not pointing into a node with inline content (doc)»
// не даёт поставить курсор ни в вопрос, ни в ответ.
function ensureValidDoc(doc: JSONContent | null | undefined): JSONContent {
  if (!doc || typeof doc !== 'object' || doc.type !== 'doc') {
    return emptyDoc()
  }
  const content = Array.isArray(doc.content) ? doc.content : []
  const cleanContent = content.filter(node => !!node && typeof node.type === 'string')
  const hasInlineBlock = cleanContent.some(node => INLINE_BLOCK_TYPES.has(node.type!))
  if (!cleanContent.length || !hasInlineBlock) {
    // Либо пусто, либо нет ни одного текстового блока — подставляем эталонный документ.
    return emptyDoc()
  }
  // Убираем разделитель/атом с краёв документа: крайние позиции должны попадать в
  // текстовый блок, иначе клик по краю резолвится в doc и курсор не ставится.
  const result = [...cleanContent]
  while (result.length && !INLINE_BLOCK_TYPES.has(result[0]!.type!)) result.shift()
  while (result.length && !INLINE_BLOCK_TYPES.has(result[result.length - 1]!.type!)) result.pop()
  if (!result.length) return emptyDoc()
  return { ...doc, content: result }
}

// Legacy-карточка (или уже richText) → один документ: вопрос + разделитель + ответ.
/**
 * Преобразует карточку в единый richText-документ: существующий richText или legacy-блоки
 * вопроса и ответа с разделителем.
 *
 * @param card исходная карточка колоды
 * @returns нормализованный ProseMirror-документ
 */
export function cardToDoc(card: Card): JSONContent {
  const frontBlock = card.front?.blocks?.[0]
  const frontDoc = blockDoc(frontBlock)
  if (frontDoc) return ensureValidDoc(normalizeDoc(frontDoc))

  const question = sideNodes(card.front)
  const answer = sideNodes(card.back)
  const content: JSONContent[] = [...(question.length ? question : [paragraph()]), divider(), ...(answer.length ? answer : [paragraph()])]
  return ensureValidDoc({ type: 'doc', content })
}

// Документ → блоки для сохранения: единственный richText-блок в front, back пустой.
/**
 * Упаковывает richText-документ обратно в единственный блок лицевой стороны карточки.
 *
 * @param doc ProseMirror-документ карточки
 * @returns стороны карточки для сохранения
 */
export function cardContentFromDoc(doc: JSONContent): { front: CardSide; back: CardSide } {
  return {
    front: { blocks: [{ type: 'richText', data: { doc } as RichTextData }] },
    back: { blocks: [] },
  }
}

// --- richText-блок ---

/** Проверяет, что блок является richText-блоком с документом Tiptap. */
export function isRichTextBlock(block: ContentBlock | undefined | null): block is ContentBlock & { data: RichTextData } {
  return !!block && block.type === 'richText' && !!block.data && typeof block.data === 'object' && 'doc' in block.data
}

/** Возвращает документ из richText-блока или null для остальных типов. */
export function blockDoc(block: ContentBlock | undefined | null): JSONContent | null {
  return isRichTextBlock(block) ? block.data.doc : null
}

// --- разделение на вопрос/ответ (для тренировки и read-only) ---

/** Документ, разделённый на вопрос и ответ по узлу-разделителю. */
export interface SplitDoc { question: JSONContent; answer: JSONContent }

// Разрезает документ по первому узлу-разделителю: до него — вопрос, после — ответ.
/**
 * Разрезает документ по первому разделителю на вопрос и ответ.
 *
 * @param doc полный документ карточки
 * @returns части вопроса и ответа; пустые части нормализуются
 */
export function splitDoc(doc: JSONContent): SplitDoc {
  const content = Array.isArray(doc.content) ? doc.content : []
  const idx = content.findIndex(node => node?.type === ANSWER_DIVIDER)
  if (idx < 0) {
    // Разделителя нет — считаем всё вопросом, ответ пуст.
    return { question: { type: 'doc', content: content.length ? content : [paragraph()] }, answer: emptyDocAnswer() }
  }
  const question = content.slice(0, idx)
  const answer = content.slice(idx + 1)
  return {
    question: { type: 'doc', content: question.length ? question : [paragraph()] },
    answer: { type: 'doc', content: answer.length ? answer : [paragraph()] },
  }
}

function emptyDocAnswer(): JSONContent {
  return { type: 'doc', content: [paragraph()] }
}

// Документ из одной строки (вопрос) + разделитель + пустой ответ — для создания карточки.
/**
 * Создаёт документ карточки из одной строки вопроса и пустого ответа.
 *
 * @param text текст вопроса (поддерживает inline-markdown)
 * @returns ProseMirror-документ с разделителем
 */
export function docFromText(text: string): JSONContent {
  const question = text.trim() ? [paragraph(inlineNodes(text))] : [paragraph()]
  return { type: 'doc', content: [...question, divider(), paragraph()] }
}
