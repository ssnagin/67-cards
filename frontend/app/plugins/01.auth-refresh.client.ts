import { useAuthSession } from '~/composables/auth/useAuthSession'

// Проактивное обновление сессии: за ~2 минуты до истечения access-JWT, при возврате на вкладку
// и после долгого сна вкладки. refreshSession() single-flight, поэтому параллельные вызовы безопасны.
export default defineNuxtPlugin((nuxtApp) => {
  const auth = useAuth()
  const session = useAuthSession()
  let timer: ReturnType<typeof setTimeout> | undefined
  let disposed = false

  function schedule() {
    clearTimeout(timer)
    if (disposed || !auth.refreshToken.value) return
    const exp = session.expiresAt()
    const delay = exp ? Math.min(Math.max(exp - Date.now() - 120_000, 5_000), 2_147_000_000) : 60_000
    timer = setTimeout(() => { void refreshIfNeeded() }, auth.token.value ? delay : 5_000)
  }

  async function refreshIfNeeded(bufferMs = 120_000) {
    if (disposed || !auth.refreshToken.value) return
    if (session.shouldRefresh(bufferMs)) {
      const ok = await session.refreshSession()
      if (!ok) await session.clearSession()
    }
    schedule()
  }

  // Токен появился/обновился/очистился — пересчитываем таймер.
  watch(
    [() => auth.token.value, () => auth.refreshToken.value, () => auth.status.value],
    () => { schedule() },
    { immediate: true },
  )

  const onVisibility = () => { if (document.visibilityState === 'visible') void refreshIfNeeded(5 * 60 * 1000) }
  const onFocus = () => { void refreshIfNeeded(5 * 60 * 1000) }
  document.addEventListener('visibilitychange', onVisibility)
  window.addEventListener('focus', onFocus)

  const cleanup = () => {
    disposed = true
    clearTimeout(timer)
    document.removeEventListener('visibilitychange', onVisibility)
    window.removeEventListener('focus', onFocus)
  }
  window.addEventListener('pagehide', cleanup, { once: true })
  nuxtApp.hook('app:mounted', () => { schedule() })
})
