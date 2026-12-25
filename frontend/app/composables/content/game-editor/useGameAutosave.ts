import { computed, reactive, ref } from 'vue'
import type { GameDraft } from '../../../types/content/game'
import type { GameSavePayload, SaveOutcome } from './useGameDocument.ts'

/**
 * Единый контроллер записи игры: debounce-автосохранение по логическим областям,
 * сериализованная очередь запросов и защита от устаревших планов сохранения.
 * Гарантирует, что на сервер уходит всегда самый свежий подготовленный payload.
 */
export type AutosaveState = 'idle' | 'dirty' | 'saving' | 'saved' | 'error' | 'conflict'
export type SaveBuilder = (base: GameDraft) => GameSavePayload | null
export type PreparedSave = {
  build: SaveBuilder
  onSaved?: (game: GameDraft, fresh: boolean) => void
}

// Задача автосохранения одной области (key: 'stage', 'settings', 'title').
// version — счётчик правок: план из очереди считается устаревшим, если версия
// изменилась (пользователь успел редактировать дальше). waiting — план уже в очереди.
type Task = {
  prepare: () => PreparedSave | null
  timer?: ReturnType<typeof setTimeout>
  version: number
  dirty: boolean
  waiting: boolean
}

type QueueItem = {
  key: string
  task: Task
  version: number
  plan: PreparedSave
  resolve?: (ok: boolean, fresh: boolean) => void
}

// Единый контроллер записи: debounce, сериализация, trailing-сохранение свежих правок.
// epoch инкрементируется при reset()/dispose(): результат уже отправленного запроса,
// вернувшегося после сброса, отбрасывается и не трогает состояние нового документа.
export function useGameAutosave(options: {
  getConfirmed: () => GameDraft | undefined
  write: (payload: GameSavePayload) => Promise<SaveOutcome>
}) {
  const tasks = reactive(new Map<string, Task>())
  const queue: QueueItem[] = []
  const saving = ref(false)
  const saveFailed = ref(false)
  const saveConflict = ref(false)
  const everSaved = ref(false)
  let drainPromise: Promise<boolean> | null = null
  let disposed = false
  let failing = false
  let epoch = 0

  // Есть ли несохранённые изменения в любой области (учитывая и очередь).
  /** true, если хотя бы одна задача dirty или в очереди остался невыполненный план. */
  const hasDirty = computed(() => {
    for (const task of tasks.values()) if (task.dirty) return true
    return queue.length > 0
  })
  const state = computed<AutosaveState>(() => {
    if (saveConflict.value) return 'conflict'
    if (saveFailed.value) return 'error'
    if (saving.value) return 'saving'
    if (hasDirty.value) return 'dirty'
    return everSaved.value ? 'saved' : 'idle'
  })

  function ensureTask(key: string): Task {
    let task = tasks.get(key)
    if (!task) {
      task = { prepare: () => null, version: 0, dirty: false, waiting: false }
      tasks.set(key, task)
    }
    return task
  }

  function clearTimer(task: Task) {
    if (task.timer) clearTimeout(task.timer)
    task.timer = undefined
  }

  function enqueue(item: QueueItem) {
    queue.push(item)
    void drain()
  }

  // Обработка очереди: строго последовательно, один запрос за раз.
  // План, ставший устаревшим (version изменился или задача не dirty), молча
  // пропускается. build() вызывается на самом свежем подтверждённом документе,
  // поэтому конкурентные правки разных областей не затирают друг друга.
  async function runDrain(): Promise<boolean> {
    let ok = true
    failing = false
    while (queue.length && !disposed) {
      const item = queue[0]!
      const task = tasks.get(item.key)
      if (!task || !task.dirty || task.version !== item.version) {
        queue.shift()
        if (task) task.waiting = queue.some(entry => entry.key === item.key)
        item.resolve?.(false, false)
        continue
      }
      const base = options.getConfirmed()
      if (!base) {
        queue.shift()
        task.waiting = false
        item.resolve?.(false, false)
        ok = false
        break
      }
      const payload = item.plan.build(base)
      if (!payload) {
        queue.shift()
        task.waiting = false
        const freshNoop = tasks.get(item.key) === task && task.version === item.version
        if (freshNoop) {
          task.dirty = false
          if (!task.timer) tasks.delete(item.key)
        }
        item.plan.onSaved?.(base, freshNoop)
        item.resolve?.(true, freshNoop)
        continue
      }
      queue.shift()
      saving.value = true
      saveFailed.value = false
      saveConflict.value = false
      // Фиксируем epoch до отправки: если за время запроса случился reset()/dispose(),
      // вернувшийся результат игнорируется (документ уже другой).
      const outcomeRunEpoch = epoch
      const outcome = await options.write(payload)
      saving.value = false
      if (outcomeRunEpoch !== epoch) { item.resolve?.(false, false); break }
      // fresh — правки этой задачи не менялись с момента постановки в очередь;
      // если менялись, onSaved не должен закрывать форму или обновлять её.
      const fresh = tasks.get(item.key) === task && task.version === item.version
      task.waiting = queue.some(entry => entry.key === item.key)
      if (!outcome.ok) {
        // stale — документ сменился под нами, очередь прерывается без ошибки;
        // conflict — серверная версия устарела (409), дальше не пишем до переноса;
        // прочая ошибка — помечаем задачу dirty и сбрасываем всю остаточную очередь.
        if (outcome.stale) { item.resolve?.(false, false); break }
        ok = false
        failing = true
        task.dirty = true
        if (outcome.conflict) saveConflict.value = true
        else saveFailed.value = true
        for (const rest of queue.splice(0)) rest.resolve?.(false, false)
        item.resolve?.(false, false)
        break
      }
      everSaved.value = true
      if (fresh) {
        task.dirty = false
        if (!task.timer) tasks.delete(item.key)
      }
      item.plan.onSaved?.(outcome.game, fresh)
      item.resolve?.(true, fresh)
    }
    return ok && !failing
  }

  // Single-flight: параллельные вызовы drain() переиспользуют один промис,
  // а по его завершении при непустой очереди запускают ещё один проход.
  function drain(): Promise<boolean> {
    if (drainPromise) return drainPromise
    drainPromise = (async () => {
      try {
        return await runDrain()
      } finally {
        drainPromise = null
        if (queue.length && !disposed && !failing) void drain()
      }
    })()
    return drainPromise
  }

  /**
   * Ставит дебаунс-сохранение задачи с ключом key: prepare() вызывается через delay мс,
   * и если версия задачи не устарела — её план попадает в очередь отправки.
   * Повторный вызов до истечения таймера перезапускает отсчёт (классический debounce).
   */
  function schedule(key: string, delay: number, prepare: () => PreparedSave | null) {
    if (disposed || saveConflict.value) return
    const task = ensureTask(key)
    clearTimer(task)
    task.prepare = prepare
    task.dirty = true
    task.version++
    const scheduledVersion = task.version
    saveFailed.value = false
    task.timer = setTimeout(() => {
      task.timer = undefined
      if (disposed || task.version !== scheduledVersion || !task.dirty) return
      const plan = task.prepare()
      if (!plan) return
      task.waiting = true
      enqueue({ key, task, version: task.version, plan })
    }, delay)
  }

  /**
   * Немедленное сохранение задачи: план строится сразу и отправляется без ожидания.
   * Возвращает промис с результатом (успех/неудача) — им пользуются вызывающие
   * операции (закрытие формы, удаление этапа, переход в лобби).
   */
  function saveNow(key: string, prepare: () => PreparedSave | null): Promise<boolean> {
    if (disposed) return Promise.resolve(false)
    if (saveConflict.value) return Promise.resolve(false)
    const task = ensureTask(key)
    clearTimer(task)
    task.prepare = prepare
    task.dirty = true
    task.version++
    failing = false
    saveFailed.value = false
    const plan = prepare()
    if (!plan) return Promise.resolve(false)
    task.waiting = true
    return new Promise<boolean>((resolve) => {
      enqueue({ key, task, version: task.version, plan, resolve: ok => resolve(ok) })
    })
  }

  /**
   * Синхронный flush всех областей: отменяет таймеры, отправляет накопленное и
   * дожидается, пока очередь опустеет. Цикл (до 60 попыток) нужен потому, что
   * за время drain() пользователь мог успеть что-то изменить — такие правки
   * подхватываются следующим проходом, пока есть dirty-задачи.
   */
  async function flush(): Promise<boolean> {
    if (disposed) return false
    if (saveConflict.value) return false
    failing = false
    for (let attempt = 0; attempt < 60; attempt++) {
      // Отменяем таймеры и немедленно отправляем все ожидающие правки.
      for (const [key, task] of tasks) {
        if (!task.dirty || task.waiting) continue
        clearTimer(task)
        const plan = task.prepare()
        if (!plan) return false
        task.waiting = true
        enqueue({ key, task, version: task.version, plan })
      }
      if (drainPromise) {
        const ok = await drainPromise
        if (!ok) return false
        continue
      }
      if (queue.length) {
        const ok = await drain()
        if (!ok) return false
        continue
      }
      if (![...tasks.values()].some(task => task.dirty || task.waiting)) return true
      if (failing) return false
      if (![...tasks.values()].some(task => task.timer)) return false
    }
    return false
  }

  /** Полностью отменяет задачу области: и отложенный таймер, и уже поставленные в очередь планы. */
  function cancelScheduled(key: string) {
    const task = tasks.get(key)
    if (!task) return
    clearTimer(task)
    task.dirty = false
    task.waiting = false
    tasks.delete(key)
    for (let index = queue.length - 1; index >= 0; index--) {
      if (queue[index]!.key === key) {
        const [removed] = queue.splice(index, 1)
        removed?.resolve?.(false, false)
      }
    }
  }

  /** Повторяет сохранение после ошибки (сбрасывает флаг ошибки и выполняет flush). */
  function retry(): Promise<boolean> {
    saveFailed.value = false
    return flush()
  }

  function clearFailure() {
    saveFailed.value = false
  }

  // Сброс к исходному состоянию (например, при смене игры в роуте): epoch++
  // обесценивает результат уже отправленного запроса, очередь разрешается отказом.
  function reset() {
    epoch++
    for (const task of tasks.values()) clearTimer(task)
    tasks.clear()
    for (const item of queue.splice(0)) item.resolve?.(false, false)
    saving.value = false
    saveFailed.value = false
    saveConflict.value = false
    everSaved.value = false
    failing = false
  }

  function dispose() {
    disposed = true
    epoch++
    for (const task of tasks.values()) clearTimer(task)
    tasks.clear()
    for (const item of queue.splice(0)) item.resolve?.(false, false)
  }

  return { state, saving, hasDirty, schedule, saveNow, flush, cancelScheduled, retry, clearFailure, reset, dispose }
}
