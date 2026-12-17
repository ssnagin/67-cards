import type { LoginData, RegisterData } from '~/types/user/auth/userAuth'
import { useAuthSession } from '~/composables/auth/useAuthSession'

export class SessionConfirmationError extends Error {
  constructor() {
    super('Не удалось получить данные пользователя после входа. Попробуйте ещё раз.')
    this.name = 'SessionConfirmationError'
  }
}

export default function useAppAuth() {
  const auth = useAuth()
  const session = useAuthSession()

  async function login(data: LoginData) {
    await auth.signIn(data, { redirect: false })
    // NuxtAuth может вернуть управление без ошибки, если токен или /me не получены.
    if (auth.status.value !== 'authenticated') throw new SessionConfirmationError()
  }

  async function register(data: RegisterData) {
    return auth.signUp(data, { preventLoginFlow: true, redirect: false })
  }

  async function logout() {
    await auth.signOut({ redirect: false })
  }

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
