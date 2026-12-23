import type { Ref } from 'vue'
import type { HostLobbySession } from '~/utils/apiEndpoints'

/**
 * Строит ссылку-приглашение для текущей лобби-сессии ведущего.
 * Один и тот же адрес используется на экране ведущего и на общем экране.
 *
 * @param session реактивная ссылка на открытую сессию ведущего
 * @returns computed-URL вида `<origin>/join?code=...&inviteId=...`
 *          или пустая строка до появления сессии/на сервере
 */
export function useInviteUrl(session: Ref<HostLobbySession | undefined>) {
  const config = useRuntimeConfig()
  return computed(() => {
    if (!session.value || !import.meta.client) return ''
    const url = new URL(`${config.app.baseURL}join`, window.location.origin)
    url.searchParams.set('code', session.value.code)
    url.searchParams.set('inviteId', session.value.inviteId)
    return url.toString()
  })
}
