import { Node, mergeAttributes } from '@tiptap/core'

// Узел-разделитель «Ответ»: делит единый документ карточки на вопрос (до него)
// и ответ (после). Атомарный leaf-блок (как horizontalRule): без содержимого,
// но АТОМАРНЫЙ — иначе ProseMirror ломает схему doc (TextSelection endpoint error)
// и в документ нельзя поставить курсор. После него всегда идёт параграф.
// Имя совпадает с ANSWER_DIVIDER в utils/content/richText.ts.
export const AnswerDivider = Node.create({
  name: 'answerDivider',
  group: 'block',
  atom: true,
  selectable: true,
  draggable: true,

  addOptions() {
    return { HTMLAttributes: {} }
  },

  parseHTML() {
    return [{ tag: 'div[data-answer-divider]' }]
  },

  renderHTML({ HTMLAttributes }) {
    // Без текста: линия рисуется CSS (::before/::after) в RichTextEditor/renderDoc.
    return ['div', mergeAttributes(this.options.HTMLAttributes, HTMLAttributes, { 'data-answer-divider': '' })]
  },

  addCommands() {
    return {
      // Вставка разделителя + пустой параграф после (чтобы можно было сразу печатать ответ).
      setAnswerDivider: () => ({ chain }) =>
        chain().insertContent([{ type: this.name }, { type: 'paragraph' }]).run(),
    }
  },
})

// Регистрируем команду в типах Tiptap.
declare module '@tiptap/core' {
  interface Commands<ReturnType> {
    answerDivider: {
      setAnswerDivider: () => ReturnType
    }
  }
}
