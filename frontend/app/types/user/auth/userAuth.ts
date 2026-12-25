import type { User } from '../user'

/** Данные входа: email и пароль. */
export type LoginData = {
  email: string
  password: string
}

/** Данные регистрации: те же поля, что при входе, плюс желаемое имя пользователя. */
export type RegisterData = LoginData & {
  username: string
}

/** Пара токенов, возвращаемая при входе, регистрации или обновлении сессии. */
export type AuthResponse = {
  accessToken: string
  tokenType: 'Bearer'
  refreshToken?: string
}

/** Универсальный ответ об успешном статусе операции. */
export type StatusResponse = { status: 'OK' }

/** Данные текущего пользователя, полученные от защищённого API. */
export type UserResponse = User

/**
 * Описание типа ответа от сервера для защиты от CSRF.
 * Исторические типы: текущий JWT API и useApi их не используют.
 */
export type CsrfResponse = {
    headerName: string
    token: string
}

/** HTTP-методы, для которых исторический клиент запрашивал CSRF-токен. */
export const csrfMethods = new Set<string>([
  'POST', 'PUT', 'PATCH', 'DELETE'
])
