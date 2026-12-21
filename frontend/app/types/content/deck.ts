/** Тип колоды: обычная, квиз или «Своя игра». */
export type DeckType = 'NORMAL' | 'QUIZ' | 'JEOPARDY'

// Коллекция карточек (Mongo «decks»). Ответ Spring Page<Deck> приходит как
// { content: Deck[], totalElements, ... } — для списка используем поле content.
/** Колода карточек (Mongo-документ), принадлежащая пользователю. */
export type Deck = {
  id: string
  ownerId: number
  title: string
  type?: DeckType
  description: string | null
  isPublic: boolean
  createdAt: string
  updatedAt: string
}

/** Страница списка колод в формате Spring Page. */
export type DeckPage = {
  content: Deck[]
  totalElements: number
  totalPages: number
  number: number
  size: number
}

// Тело запроса на создание коллекции (POST /api/decks). title обязателен, description опционален.
/** Тело запроса на создание колоды (POST /api/decks). */
export type CreateDeckPayload = {
  title: string
  description?: string
  type?: DeckType
  isPublic: boolean
}
