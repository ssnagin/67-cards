import type { LoginData, RegisterData } from '~/types/user/auth/userAuth'
import { useAuthSession } from '~/composables/auth/useAuthSession'

/**
 * Ошибка подтверждения сессии после входа: NuxtAuth завершил вход без ошибки,
 * но профиль пользователя или access-токен так и не были получены.
 */
export class SessionConfirmationError extends Error {
  constructor() {
    super('Не удалось получить данные пользователя после входа. Попробуйте ещё раз.')
    this.name = 'SessionConfirmationError'
  }
}

/**
 * Обёртка над NuxtAuth для входа, регистрации, выхода и восстановления сессии.
 * Возвращает реактивные `user`/`status` и методы жизненного цикла авторизации.
 */
export default function useAppAuth() {
  const auth = useAuth()
  const session = useAuthSession()

  /**
   * Выполняет вход по email/паролю и проверяет, что профиль пользователя действительно загружен.
   *
   * @throws SessionConfirmationError если после входа нет подтверждённой сессии
   */
  async function login(data: LoginData) {
    await auth.signIn(data, { redirect: false })
    // NuxtAuth может вернуть управление без ошибки, если токен или /me не получены.
    if (auth.status.value !== 'authenticated') throw new SessionConfirmationError()
  }

  /** Регистрирует пользователя без автоматического входа (далее выполняется вход). */
  async function register(data: RegisterData) {
    return auth.signUp(data, { preventLoginFlow: true, redirect: false })
  }

  /** Завершает сессию локально и отзывает refresh-токен на сервере. */
  async function logout() {
    await auth.signOut({ redirect: false })
  }

  /**
   * Восстанавливает сессию после перезагрузки страницы: обновляет истекающий
   * access-токен по refresh-cookie и при необходимости загружает профиль через `/me`.
   */
  async function ensureInitialized() {
    if (auth.data.value) {
      // Профиль уже загружен, но access-токен мог подойти к истечению.
      if (session.shouldRefresh()) await session.refreshSession()
      return
    }
    // После закрытой вкладки access-cookie мог истечь, а refresh-cookie остаться — восстанавливаем сессию.
    if (session.shouldRefresh()) {
      const refreshed = await session.refreshSession()
      if (refreshed) return
      if (!auth.token.value) return
    }
    if (auth.token.value) await auth.getSession()
  }

  return { user: auth.data, status: auth.status, login, register, logout, ensureInitialized }
}
