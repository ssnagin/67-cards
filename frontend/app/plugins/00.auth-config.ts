export default defineNuxtPlugin({
  name: 'auth-config',
  enforce: 'pre',
  setup() {
    const config = useRuntimeConfig()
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
