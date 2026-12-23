import StarterKit from '@tiptap/starter-kit'
import { TableKit } from '@tiptap/extension-table/kit'
import { generateHTML } from '@tiptap/core'
import DOMPurify from 'dompurify'
import type { JSONContent } from '@tiptap/core'

// Единый набор расширений для генерации HTML из richText-документа (должен совпадать
// с набором редактора RichTextEditor, чтобы read-only и редактор рендерились одинаково).
const extensions = [
  StarterKit.configure({ heading: { levels: [1, 2, 3] } }),
  TableKit,
]

// Безопасный HTML из ProseMirror JSON: generateHTML → DOMPurify.sanitize.
// v-html допустимо только с результатом этой функции.
/**
 * Рендерит richText-документ Tiptap в очищенный HTML для read-only отображения.
 *
 * @param doc ProseMirror JSON-документ или null
 * @returns безопасный HTML; пустая строка для пустого или повреждённого документа
 */
export function renderDoc(doc: JSONContent | null | undefined): string {
  if (!doc) return ''
  try {
    return DOMPurify.sanitize(generateHTML(doc, extensions))
  } catch {
    return ''
  }
}
