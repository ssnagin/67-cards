import assert from 'node:assert/strict'
import test from 'node:test'
import { currentDisplaySession, readDisplaySession } from '../app/utils/content/display-session.mjs'

test('display does not reuse another room after a route change', () => {
  const session = { id: 'first', status: 'RUNNING' }
  assert.equal(currentDisplaySession(session, 'first'), session)
  assert.equal(currentDisplaySession(session, 'second'), undefined)
})

test('display polls the lobby until the game starts', async () => {
  let games = 0
  const lobby = { status: 'LOBBY', code: '123456', players: [] }
  const waiting = await readDisplaySession(undefined, async () => lobby, async () => { games++; return { status: 'RUNNING' } })
  assert.equal(waiting.session, lobby)
  assert.equal(waiting.game, undefined)
  assert.equal(games, 0)
  const started = await readDisplaySession(lobby, async () => ({ ...lobby, status: 'RUNNING' }), async () => { games++; return { status: 'RUNNING' } })
  assert.equal(started.game.status, 'RUNNING')
  assert.equal(games, 1)
})

test('display polls only game while running and reflects finish and closure', async () => {
  let sessions = 0
  const previous = { status: 'RUNNING', code: '123456', players: [] }
  const loadSession = async () => { sessions++; return previous }
  const finished = await readDisplaySession(previous, loadSession, async () => ({ status: 'FINISHED' }))
  assert.equal(finished.session.status, 'FINISHED')
  assert.equal(finished.session.code, '123456')
  assert.equal(finished.game.status, 'FINISHED')
  const closed = await readDisplaySession(finished.session, loadSession, async () => ({ status: 'CLOSED' }))
  assert.equal(closed.session.status, 'CLOSED')
  assert.equal(closed.game, undefined)
  assert.equal(sessions, 0)
})

test('display does not turn a failed poll into successful state', async () => {
  await assert.rejects(readDisplaySession({ status: 'RUNNING' }, async () => ({}), async () => { throw new Error('offline') }), /offline/)
})
