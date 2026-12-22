import type { EndpointConfig } from "~/utils/apiEndpoints"
import { useAuthSession } from '~/composables/auth/useAuthSession'
import { normalizeGameView, type PlayViewResponse } from '~/utils/normalizeGameView'

/**
 * Клиент API-сервера. Все эндпоинты описаны в `utils/apiEndpoints` (см. `EndpointConfig`),
 * базовый адрес берётся из `runtimeConfig.public.apiBase`. В компонентах и composable'ах
 * используется только как `useApi().request(apiEndpoints.xxx.yyy, { body })`.
 */
export const useApi = () => {

  const config = useRuntimeConfig()
  const auth = useAuth()
  const session = useAuthSession()

  type FetchOptions = NonNullable<Parameters<typeof fetcher>[1]>

  type RequestOptions<Body> = Omit<
    FetchOptions,
    'method' | 'body' | 'baseURL' | 'credentials'
  > & {
    body?: Body
  }

  const fetcher = $fetch.create({
    baseURL: config.public.apiBase,
    // Bearer-токен передаётся явно, cookies API не доверяет.
    credentials: 'omit',
  })

  /**
   * Выполняет запрос к API с автоматической подстановкой Bearer-токена,
   * проактивным обновлением почти истёкшей сессии и однократным повтором
   * после 401 через refresh-токен. Для auth- и гостевых lobby-эндпоинтов
   * пользовательская сессия не используется.
   *
   * @param endpoint описание пути, метода и типов запроса/ответа
   * @param options дополнительные параметры fetch (query, body и т.п.)
   * @returns распарсенный ответ сервера
   */
  async function request<
    Body extends Record<string, unknown> | undefined,
    Response,
  >(
    endpoint: EndpointConfig<Body, Response>,
    options?: RequestOptions<Body>,
  ): Promise<Response> {

    // Пользовательская авторизация нужна только не для auth- и гостевых (lobby) методов.
    const isAuthEndpoint = endpoint.path.startsWith('/api/auth/')
    const isGuestEndpoint = endpoint.path.startsWith('/api/lobby/')
    const usesSession = !isAuthEndpoint && !isGuestEndpoint

    function buildHeaders() {
      const value = new Headers(options?.headers)
      value.delete('Authorization')
      if (usesSession && auth.token.value) value.set('Authorization', auth.token.value)
      return value
    }

    if (usesSession) {
      // Проактивно обновляем почти истёкший access-токен, чтобы запрос не упал в 401.
      if (session.shouldRefresh()) {
        const refreshed = await session.refreshSession()
        if (!refreshed && !auth.token.value) await session.clearSession()
      }
    }

    // Только эндпоинты игрового View используют вложенную форму ответа.
    const decode = (value: Response): Response => endpoint.gameView
      ? normalizeGameView(value as PlayViewResponse) as Response
      : value

    try {
      return decode(await fetcher<Response>(endpoint.path, {
        ...options,
        method: endpoint.method,
        headers: buildHeaders(),
      }) as Response)
    }
    catch (error: unknown) {
      const statusCode = (error as { statusCode?: number }).statusCode
      // 401: пробуем один раз обновить сессию по refresh-токену и повторить исходный запрос.
      if (statusCode === 401 && usesSession) {
        const refreshed = await session.refreshSession()
        if (refreshed) {
          try {
            return decode(await fetcher<Response>(endpoint.path, {
              ...options,
              method: endpoint.method,
              headers: buildHeaders(),
            }) as Response)
          } catch (retryError: unknown) {
            if ((retryError as { statusCode?: number }).statusCode === 401) await session.clearSession()
            throw retryError
          }
        }
        await session.clearSession()
      }
      throw error
    }
  }

  return {
    request
  }
}
