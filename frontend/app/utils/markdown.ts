import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'

// Один экземпляр markdown-it на всё приложение.
// html: false — сырой HTML в контенте не разворачивается (защита от XSS до sanitize).
// linkify + breaks — ссылки и одиночные переносы строк, как привычно в заметках.
const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

// Рендерит markdown-строку в безопасный HTML.
// v-html допустимо только с результатом этой функции: DOMPurify удаляет скрипты/события.
export function renderMarkdown(source: string): string {
  const raw = md.render(source ?? '')
  return DOMPurify.sanitize(raw)
}
