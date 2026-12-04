import test from 'node:test'
import assert from 'node:assert/strict'
import { computed, reactive, ref } from 'vue'
import { useCardDraft } from '../app/composables/content/useCardDraft.ts'

test('quiz option edits save when the draft contains nested Vue proxies', async () => {
  Object.assign(globalThis, { computed, ref })
  const card = reactive({
    id: 'card-1',
    deckId: 'deck-1',
    front: { blocks: [{ type: 'text', content: 'Столица Италии?' }] },
    back: { blocks: [] },
  })
  let saved
  const draft = useCardDraft(card, async snapshot => {
    saved = snapshot
    return snapshot
  })

  try {
    draft.draft.value = { ...draft.draft.value, quizOptions: ['Рим', 'Милан'], correctOption: 0 }
    draft.edit()
    assert.equal(await draft.flush(), true)
    assert.equal(draft.dirty.value, false)
    assert.deepEqual(saved.quizOptions, ['Рим', 'Милан'])
    assert.equal(saved.correctOption, 0)
    assert.deepEqual(saved.front, card.front)
  } finally {
    draft.dispose()
  }
})
