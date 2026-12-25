export default defineNuxtPlugin({
  name: 'auth-config',
  enforce: 'pre',
  setup() {
    const config = useRuntimeConfig()
    // Пустой apiBase = API на том же origin через прокси Nuxt (routeRules /api/**).
    // Nuxt обязательно должен получить абсолютный origin: иначе глобальный $fetch
    // добавляет app.baseURL («/67-cards/») и запрос уходит на /67-cards/api/... .
    if (!config.public.apiBase && import.meta.client) config.public.apiBase = window.location.origin
    // NuxtAuth получает адрес API-сервера во время выполнения, а не при сборке.
    config.public.auth.baseURL = config.public.apiBase
    const provider = config.public.auth.provider
    if (provider.type === 'local') {
      const secure = import.meta.client && location.protocol === 'https:'
      provider.token.cookieName = '67cards.token'
      provider.token.secureCookieAttribute = secure
      if (provider.refresh?.token) {
        provider.refresh.token.cookieName = '67cards.refresh'
        provider.refresh.token.secureCookieAttribute = secure
      }
    }
  },
})
