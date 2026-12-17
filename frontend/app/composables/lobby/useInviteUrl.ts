import type { Ref } from 'vue'
import type { HostLobbySession } from '~/utils/apiEndpoints'

// The same invitation is used on the host screen and on the shared display.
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
