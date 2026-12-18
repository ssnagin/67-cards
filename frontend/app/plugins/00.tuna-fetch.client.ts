// Tuna при первом открытии домена в браузере отвечает HTML-заглушкой
// «Требуется подтверждение» на обычные запросы, включая fetch к /api.
// Заголовок tuna-skip-browser-warning отключает эту проверку для API-запросов.
// Добавляем его только для same-origin /api, чтобы не ломать CORS внешнего API.
export default defineNuxtPlugin({
  name: 'tuna-fetch-header',
  enforce: 'pre',
  setup() {
    if (!import.meta.client) return
    const originalFetch = window.fetch
    window.fetch = (input, init) => {
      try {
        const rawUrl = input instanceof Request ? input.url : input instanceof URL ? input.href : String(input)
        const url = new URL(rawUrl, window.location.href)
        const isSameOriginApi = url.origin === window.location.origin
          && (url.pathname.startsWith('/api/') || url.pathname.startsWith('/67-cards/api/'))
        if (isSameOriginApi) {
          const headers = new Headers(init?.headers ?? (input instanceof Request ? input.headers : undefined))
          headers.set('tuna-skip-browser-warning', '1')
          return originalFetch(input, { ...init, headers })
        }
      } catch {
        // Некорректный URL — отправляем запрос как есть.
      }
      return originalFetch(input, init)
    }
  },
})
