import { onBeforeUnmount, onMounted, ref } from 'vue'

export function useGameNavigationGuard(options: {
  isDirty: () => boolean
  isBusy: () => boolean
  flush: () => Promise<boolean>
}) {
  const bypassGuard = ref(false)

  function warnUnsaved(event: BeforeUnloadEvent) {
    if (options.isBusy() || options.isDirty()) {
      event.preventDefault()
      event.returnValue = ''
    }
  }

  async function guardUnsaved() {
    if (bypassGuard.value) return true
    if (!await options.flush()) return false
    return true
  }

  async function runWithoutGuard<T>(action: () => Promise<T>): Promise<T> {
    bypassGuard.value = true
    try { return await action() }
    finally { bypassGuard.value = false }
  }

  onMounted(() => window.addEventListener('beforeunload', warnUnsaved))
  onBeforeUnmount(() => window.removeEventListener('beforeunload', warnUnsaved))
  onBeforeRouteLeave(guardUnsaved)
  onBeforeRouteUpdate(guardUnsaved)

  return { bypassGuard, guardUnsaved, runWithoutGuard }
}
