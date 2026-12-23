import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'

/**
 * Общий экземпляр markdown-it для всего приложения.
 * HTML отключён, ссылки и одиночные переносы строк включены для привычного
 * отображения заметок; итоговый HTML дополнительно очищается через DOMPurify.
 */
const md = new MarkdownIt({ html: false, linkify: true, breaks: true })

/**
 * Рендерит markdown-строку в безопасный HTML для вставки через `v-html`.
 * DOMPurify удаляет скрипты и обработчики событий, поэтому сырой HTML из
 * пользовательского контента не исполняется.
 *
 * @param source исходный markdown-текст карточки или вопроса
 * @returns очищенный HTML
 */
export function renderMarkdown(source: string): string {
  const raw = md.render(source ?? '')
  return DOMPurify.sanitize(raw)
}
