import { apiEndpoints, type HostLobbySession } from '~/utils/apiEndpoints'
import { useApi } from '~/composables/api/useApi'

// Retry only the specific active-session conflict after explicit confirmation.
export function useOpenLobby() {
  const api = useApi()
  return async (eventId: string): Promise<HostLobbySession | null> => {
    try { return await api.request(apiEndpoints.sessions.open(eventId)) }
    catch (failure) {
      const error = failure as { statusCode?: number; data?: { message?: string } }
      if (error.statusCode !== 409 || error.data?.message !== 'У вас уже есть активное лобби. Закройте его перед созданием нового.') throw failure
      if (!window.confirm('Закрыть текущую сессию и открыть новое лобби? Игроки потеряют доступ, продолжить старую сессию будет нельзя.')) return null
      return api.request(apiEndpoints.sessions.open(eventId), { query: { replaceExisting: true } })
    }
  }
}
