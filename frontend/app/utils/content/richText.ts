import type { JSONContent } from '@tiptap/core'
import type { ContentBlock, Card, CardSide, RichTextData } from '~/types/content/card'

// Конвертеры между legacy-блоками (markdown text/list/table) и ProseMirror JSON-документом,
// который хранит Tiptap. Ленивая миграция: старые карточки (front/back) превращаются в ОДИН
// richText-блок в front с особым узлом-разделителем «Ответ» внутри документа. Бэкенд не меняется.

// Имя узла-разделителя (вопрос | ответ). Используем проверенный узел horizontalRule
// из StarterKit вместо кастомного — он гарантированно не ломает схему документа.
export const ANSWER_DIVIDER = 'horizontalRule'

// --- helpers над JSONContent ---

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
  return { type: 'paragraph', content }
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

// Legacy-карточка (или уже richText) → один документ: вопрос + разделитель + ответ.
export function cardToDoc(card: Card): JSONContent {
  const frontBlock = card.front?.blocks?.[0]
  const frontDoc = blockDoc(frontBlock)
  if (frontDoc) return normalizeDoc(frontDoc)

  const question = sideNodes(card.front)
  const answer = sideNodes(card.back)
  const content: JSONContent[] = [...(question.length ? question : [paragraph()]), divider(), ...(answer.length ? answer : [paragraph()])]
  return { type: 'doc', content }
}

// Документ → блоки для сохранения: единственный richText-блок в front, back пустой.
export function cardContentFromDoc(doc: JSONContent): { front: CardSide; back: CardSide } {
  return {
    front: { blocks: [{ type: 'richText', data: { doc } as RichTextData }] },
    back: { blocks: [] },
  }
}

// --- richText-блок ---

export function isRichTextBlock(block: ContentBlock | undefined | null): block is ContentBlock & { data: RichTextData } {
  return !!block && block.type === 'richText' && !!block.data && typeof block.data === 'object' && 'doc' in block.data
}

export function blockDoc(block: ContentBlock | undefined | null): JSONContent | null {
  return isRichTextBlock(block) ? block.data.doc : null
}

// --- разделение на вопрос/ответ (для тренировки и read-only) ---

export interface SplitDoc { question: JSONContent; answer: JSONContent }

// Разрезает документ по первому узлу-разделителю: до него — вопрос, после — ответ.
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
export function docFromText(text: string): JSONContent {
  const question = text.trim() ? [paragraph(inlineNodes(text))] : [paragraph()]
  return { type: 'doc', content: [...question, divider(), paragraph()] }
}
