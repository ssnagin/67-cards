import test from 'node:test'
import assert from 'node:assert/strict'
import { useGameAutosave } from '../app/composables/content/game-editor/useGameAutosave.ts'

function baseGame(revision = 1) {
  return {
    id: 'game-1', title: 'Игра', updatedAt: '2026-01-01T00:00:00Z', revision,
    initialBalance: 0, dynamicBalance: { enabled: false, leaderPenalties: [15, 10, 5], trailingBonuses: [50, 25, 15], reductionEnabled: false, leadThresholdPercent: null, reductionFaces: 1 },
    transition: { enabled: false, delay: 10 }, stages: [], publishedVersionId: null, publishedRevision: null,
  }
}

function flushPromises() {
  return new Promise(resolve => setTimeout(resolve, 0))
}

test('autosave debounces rapid edits and saves the last snapshot', async () => {
  let confirmed = baseGame()
  const writes = []
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: async payload => {
      const game = { ...confirmed, ...payload, revision: confirmed.revision + 1 }
      writes.push(payload)
      confirmed = game
      return { ok: true, game }
    },
  })
  const title = { value: 'Первое' }
  const prepare = () => ({ build: () => ({ title: title.value, stages: confirmed.stages, initialBalance: confirmed.initialBalance, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) })
  autosave.schedule('title', 8, prepare)
  title.value = 'Второе'
  autosave.schedule('title', 8, prepare)
  title.value = 'Третье'
  autosave.schedule('title', 8, prepare)
  assert.equal(await autosave.flush(), true)
  assert.deepEqual(writes.map(item => item.title), ['Третье'])
  assert.equal(confirmed.title, 'Третье')
  assert.equal(autosave.state.value, 'saved')
})

test('autosave serializes writes and does not lose edits made during an in-flight request', async () => {
  let confirmed = baseGame()
  const writes = []
  let active = 0
  let maxActive = 0
  const gates = []
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: payload => new Promise(resolve => {
      active++
      maxActive = Math.max(maxActive, active)
      writes.push(payload)
      gates.push(() => {
        const game = { ...confirmed, ...payload, revision: confirmed.revision + 1 }
        confirmed = game
        active--
        resolve({ ok: true, game })
      })
    }),
  })
  const title = { value: 'Первое' }
  const prepareTitle = () => ({ build: () => ({ title: title.value, stages: confirmed.stages, initialBalance: confirmed.initialBalance, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) })
  const first = autosave.saveNow('title', prepareTitle)
  await flushPromises()
  assert.equal(writes.length, 1)
  assert.equal(autosave.state.value, 'saving')
  title.value = 'Второе'
  autosave.schedule('title', 5, prepareTitle)
  gates[0]()
  assert.equal(await first, true)
  const flushed = autosave.flush()
  await flushPromises()
  assert.equal(writes.length, 2)
  gates[1]()
  assert.equal(await flushed, true)
  assert.equal(maxActive, 1)
  assert.deepEqual(writes.map(item => item.title), ['Первое', 'Второе'])
  assert.equal(confirmed.revision, 3)
  assert.equal(confirmed.title, 'Второе')
})

test('different sources merge sequentially using the latest confirmed revision', async () => {
  let confirmed = baseGame()
  const writes = []
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: async payload => {
      writes.push(payload)
      const game = { ...confirmed, ...payload, revision: confirmed.revision + 1 }
      confirmed = game
      return { ok: true, game }
    },
  })
  const stage = { id: 's1', type: 'QUIZ', title: 'Тема', quiz: { seconds: 30, points: 500, speedBonus: 200, wrongPenalty: 0 } }
  autosave.schedule('stage', 5, () => ({ build: base => ({ title: base.title, stages: [stage], initialBalance: base.initialBalance, transition: base.transition, dynamicBalance: base.dynamicBalance }) }))
  autosave.schedule('title', 5, () => ({ build: base => ({ title: 'Новое имя', stages: base.stages, initialBalance: base.initialBalance, transition: base.transition, dynamicBalance: base.dynamicBalance }) }))
  assert.equal(await autosave.flush(), true)
  assert.equal(writes.length, 2)
  assert.equal(confirmed.revision, 3)
  assert.equal(confirmed.title, 'Новое имя')
  assert.equal(confirmed.stages.length, 1)
})

test('failed save preserves dirty task and retry saves the latest state', async () => {
  let confirmed = baseGame()
  let attempts = 0
  const writes = []
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: async payload => {
      attempts++
      writes.push(payload.title)
      if (attempts === 1) return { ok: false, error: 'network' }
      const game = { ...confirmed, ...payload, revision: confirmed.revision + 1 }
      confirmed = game
      return { ok: true, game }
    },
  })
  const title = { value: 'Черновик' }
  const prepare = () => ({ build: () => ({ title: title.value, stages: confirmed.stages, initialBalance: confirmed.initialBalance, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) })
  autosave.schedule('title', 5, prepare)
  assert.equal(await autosave.flush(), false)
  assert.equal(autosave.state.value, 'error')
  assert.equal(autosave.hasDirty.value, true)
  assert.equal(attempts, 1)
  title.value = 'Исправлено'
  assert.equal(await autosave.flush(), true)
  assert.deepEqual(writes, ['Черновик', 'Исправлено'])
  assert.equal(confirmed.title, 'Исправлено')
  assert.equal(autosave.state.value, 'saved')
})

test('cancelScheduled really prevents a pending operation', async () => {
  const confirmed = baseGame()
  let calls = 0
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: async payload => ({ ok: true, game: { ...confirmed, ...payload, revision: 2 } }),
  })
  autosave.schedule('title', 5, () => {
    calls++
    return { build: () => ({ title: 'Отменённое', stages: confirmed.stages, initialBalance: 0, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) }
  })
  autosave.cancelScheduled('title')
  assert.equal(await autosave.flush(), true)
  await new Promise(resolve => setTimeout(resolve, 12))
  assert.equal(calls, 0)
})

test('validation failure does not mark the task saved or retry forever', async () => {
  const confirmed = baseGame()
  let writes = 0
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: async payload => {
      writes++
      return { ok: true, game: { ...confirmed, ...payload, revision: 2 } }
    },
  })
  let valid = false
  autosave.schedule('stage', 3, () => valid ? { build: () => ({ title: confirmed.title, stages: confirmed.stages, initialBalance: 0, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) } : null)
  assert.equal(await autosave.flush(), false)
  assert.equal(writes, 0)
  assert.equal(autosave.hasDirty.value, true)
  valid = true
  autosave.schedule('stage', 3, () => ({ build: () => ({ title: confirmed.title, stages: confirmed.stages, initialBalance: 0, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) }))
  assert.equal(await autosave.flush(), true)
  assert.equal(writes, 1)
})

test('saveNow reports fresh=false when a newer edit replaces it and never overwrites it with stale data', async () => {
  let confirmed = baseGame()
  let release
  const writes = []
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: payload => new Promise(resolve => {
      writes.push(payload.title)
      release = () => {
        const game = { ...confirmed, ...payload, revision: confirmed.revision + 1 }
        confirmed = game
        resolve({ ok: true, game })
      }
    }),
  })
  const title = { value: 'Старое' }
  const prepare = () => ({ build: () => ({ title: title.value, stages: confirmed.stages, initialBalance: 0, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) })
  const pending = autosave.saveNow('title', prepare)
  await flushPromises()
  title.value = 'Новое'
  autosave.schedule('title', 0, prepare)
  release()
  assert.equal(await pending, true)
  await flushPromises()
  assert.equal(writes[0], 'Старое')
  release()
  assert.equal(await autosave.flush(), true)
  assert.equal(confirmed.title, 'Новое')
})

test('revision conflict stops automatic writes and preserves local edits until reload', async () => {
  const confirmed = baseGame()
  let writes = 0
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: async () => { writes++; return { ok: false, conflict: true, error: 'revision' } },
  })
  const prepare = () => ({ build: () => ({ title: 'Локально', stages: confirmed.stages, initialBalance: 0, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }) })
  autosave.schedule('title', 3, prepare)
  assert.equal(await autosave.flush(), false)
  assert.equal(autosave.state.value, 'conflict')
  assert.equal(writes, 1)
  autosave.schedule('title', 3, prepare)
  await new Promise(resolve => setTimeout(resolve, 12))
  assert.equal(writes, 1)
  autosave.reset()
  assert.equal(autosave.state.value, 'idle')
})

test('reset during an in-flight write ignores the stale response and clears tasks', async () => {
  const confirmed = baseGame()
  let release
  let savedCallbacks = 0
  const autosave = useGameAutosave({
    getConfirmed: () => confirmed,
    write: () => new Promise(resolve => { release = () => resolve({ ok: true, game: { ...confirmed, title: 'Старый ответ', revision: 2 } }) }),
  })
  autosave.saveNow('title', () => ({ build: () => ({ title: 'Старый', stages: confirmed.stages, initialBalance: 0, transition: confirmed.transition, dynamicBalance: confirmed.dynamicBalance }), onSaved: () => { savedCallbacks++ } }))
  await flushPromises()
  autosave.reset()
  release()
  await flushPromises()
  assert.equal(savedCallbacks, 0)
  assert.equal(autosave.state.value, 'idle')
  assert.equal(confirmed.title, 'Игра')
})
