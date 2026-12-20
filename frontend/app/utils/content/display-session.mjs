// Once play has started, the game view already carries the current session status.
export async function readDisplaySession(session, loadSession, loadGame) {
  if (session && (session.status === 'RUNNING' || session.status === 'FINISHED')) {
    const game = await loadGame()
    return {
      session: { ...session, status: game.status },
      game: game.status === 'RUNNING' || game.status === 'FINISHED' ? game : undefined,
    }
  }
  const nextSession = await loadSession()
  const game = nextSession.status === 'RUNNING' || nextSession.status === 'FINISHED'
    ? await loadGame()
    : undefined
  return { session: nextSession, game }
}
