// Обновление пользовательской сессии: короткий access-JWT + ротируемый refresh-токен в cookie.
// Все обращения к auth.refresh() идут через один общий промис, иначе параллельные запросы
// предъявят один и тот же refresh-токен и сработает защита от повторного использования.

const REFRESH_BEFORE_MS = 2 * 60 * 1000
let refreshPromise: Promise<boolean> | null = null

/**
 * Возвращает время истечения JWT в миллисекундах или null, если токен не разобрать.
 *
 * @param token access-JWT с возможным префиксом `Bearer `
 * @returns timestamp истечения в мс или null при невалидном токене
 */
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

/**
 * Управление жизненным циклом клиентской сессии: проверка срока JWT,
 * single-flight обновление refresh-токена и очистка состояния.
 */
export function useAuthSession() {
  const auth = useAuth()

  /** Возвращает timestamp истечения текущего access-токена. */
  function expiresAt() {
    return tokenExpiresAt(auth.token.value)
  }

  /**
   * Проверяет, пора ли обновить access-токен (по умолчанию за 2 минуты до истечения).
   * Если access-токена нет, но есть refresh-токен — вернёт true.
   */
  function shouldRefresh(bufferMs = REFRESH_BEFORE_MS) {
    if (!auth.refreshToken.value) return false
    if (!auth.token.value) return true
    const exp = expiresAt()
    return exp !== null && exp - Date.now() <= bufferMs
  }

  /**
   * Обновляет сессию через refresh-токен. Параллельные вызовы разделяют один запрос.
   *
   * @returns true, если после обновления есть и токен, и профиль пользователя
   */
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

  /** Безопасно очищает локальную сессию и отзывает refresh-токен, игнорируя сетевые ошибки. */
  async function clearSession() {
    try { await auth.signOut({ redirect: false }) } catch { /* локальное состояние уже очищено */ }
  }

  /**
   * Обновляет почти истёкший access-токен при необходимости.
   *
   * @returns актуальное значение токена (или null/undefined, если сессии нет)
   */
  async function ensureFreshToken() {
    if (shouldRefresh()) {
      const refreshed = await refreshSession()
      if (!refreshed && !auth.token.value) await clearSession()
    }
    return auth.token.value
  }

  return { expiresAt, shouldRefresh, refreshSession, clearSession, ensureFreshToken }
}
