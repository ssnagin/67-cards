// Обновление пользовательской сессии: короткий access-JWT + ротируемый refresh-токен в cookie.
// Все обращения к auth.refresh() идут через один общий промис, иначе параллельные запросы
// предъявят один и тот же refresh-токен и сработает защита от повторного использования.

const REFRESH_BEFORE_MS = 2 * 60 * 1000
let refreshPromise: Promise<boolean> | null = null

/** Возвращает время истечения JWT в миллисекундах или null, если токен не разобрать. */
export function tokenExpiresAt(token: string | null | undefined): number | null {
  if (!token) return null
  const raw = token.replace(/^Bearer\s+/i, '')
  const parts = raw.split('.')
  if (parts.length < 2) return null
  try {
    const payload = parts[1]!.replace(/-/g, '+').replace(/_/g, '/')
    const padded = payload + '='.repeat((4 - (payload.length % 4)) % 4)
    const data = JSON.parse(atob(padded)) as { exp?: unknown }
    return typeof data.exp === 'number' ? data.exp * 1000 : null
  } catch {
    return null
  }
}

export function useAuthSession() {
  const auth = useAuth()

  function expiresAt() {
    return tokenExpiresAt(auth.token.value)
  }

  function shouldRefresh(bufferMs = REFRESH_BEFORE_MS) {
    if (!auth.refreshToken.value) return false
    if (!auth.token.value) return true
    const exp = expiresAt()
    return exp !== null && exp - Date.now() <= bufferMs
  }

  async function refreshSession(): Promise<boolean> {
    if (!auth.refreshToken.value) return false
    if (refreshPromise) return refreshPromise
    refreshPromise = (async () => {
      try {
        await auth.refresh()
        return Boolean(auth.token.value && auth.data.value)
      } catch {
        return false
      } finally {
        refreshPromise = null
      }
    })()
    return refreshPromise
  }

  async function clearSession() {
    try { await auth.signOut({ redirect: false }) } catch { /* локальное состояние уже очищено */ }
  }

  /** Обновляет почти истёкший access-токен и возвращает актуальный заголовок Authorization. */
  async function ensureFreshToken() {
    if (shouldRefresh()) {
      const refreshed = await refreshSession()
      if (!refreshed && !auth.token.value) await clearSession()
    }
    return auth.token.value
  }

  return { expiresAt, shouldRefresh, refreshSession, clearSession, ensureFreshToken }
}
