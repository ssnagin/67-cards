import avatar01 from '~/assets/avatars/avatar-01.svg?url'
import avatar02 from '~/assets/avatars/avatar-02.svg?url'
import avatar03 from '~/assets/avatars/avatar-03.svg?url'
import avatar04 from '~/assets/avatars/avatar-04.svg?url'
import avatar05 from '~/assets/avatars/avatar-05.svg?url'
import avatar06 from '~/assets/avatars/avatar-06.svg?url'
import avatar07 from '~/assets/avatars/avatar-07.svg?url'
import avatar08 from '~/assets/avatars/avatar-08.svg?url'
import avatar09 from '~/assets/avatars/avatar-09.svg?url'
import avatar10 from '~/assets/avatars/avatar-10.svg?url'
import avatar11 from '~/assets/avatars/avatar-11.svg?url'
import avatar12 from '~/assets/avatars/avatar-12.svg?url'
import avatar13 from '~/assets/avatars/avatar-13.svg?url'
import avatar14 from '~/assets/avatars/avatar-14.svg?url'
import avatar15 from '~/assets/avatars/avatar-15.svg?url'
import avatar16 from '~/assets/avatars/avatar-16.svg?url'
import avatar17 from '~/assets/avatars/avatar-17.svg?url'
import avatar18 from '~/assets/avatars/avatar-18.svg?url'
import avatar19 from '~/assets/avatars/avatar-19.svg?url'
import avatar20 from '~/assets/avatars/avatar-20.svg?url'

/** Список предустановленных аватаров игрока с адресами SVG-ассетов. */
export const AVATARS = [
  { id: 'avatar-01', url: avatar01 }, { id: 'avatar-02', url: avatar02 },
  { id: 'avatar-03', url: avatar03 }, { id: 'avatar-04', url: avatar04 },
  { id: 'avatar-05', url: avatar05 }, { id: 'avatar-06', url: avatar06 },
  { id: 'avatar-07', url: avatar07 }, { id: 'avatar-08', url: avatar08 },
  { id: 'avatar-09', url: avatar09 }, { id: 'avatar-10', url: avatar10 },
  { id: 'avatar-11', url: avatar11 }, { id: 'avatar-12', url: avatar12 },
  { id: 'avatar-13', url: avatar13 }, { id: 'avatar-14', url: avatar14 },
  { id: 'avatar-15', url: avatar15 }, { id: 'avatar-16', url: avatar16 },
  { id: 'avatar-17', url: avatar17 }, { id: 'avatar-18', url: avatar18 },
  { id: 'avatar-19', url: avatar19 }, { id: 'avatar-20', url: avatar20 },
] as const

/** Допустимый идентификатор аватара вида avatar-01…avatar-20. */
export type AvatarId = (typeof AVATARS)[number]['id']

const BY_ID = new Map<string, string>(AVATARS.map(item => [item.id, item.url]))
const TONES = ['#D95F3E', '#F29849', '#338E9B', '#7BAAA3', '#1C4D71', '#B94B30']

const AVATAR_STORAGE_KEY = '67cards:avatar'

/** Проверяет, что строка является известным идентификатором аватара. */
export function isAvatarId(value: unknown): value is AvatarId {
  return typeof value === 'string' && BY_ID.has(value)
}

/** Стабильный выбор аватарки по строке (для старых игроков без сохранённого avatar). */
export function fallbackAvatarId(seed: string | null | undefined): AvatarId {
  const text = seed?.trim() || '67cards'
  let hash = 0
  for (let index = 0; index < text.length; index++) hash = ((hash << 5) - hash + text.charCodeAt(index)) | 0
  return AVATARS[Math.abs(hash) % AVATARS.length]!.id
}

/** Возвращает валидный аватар или стабильно подставляет запасной по seed. */
export function resolvedAvatarId(avatar: string | null | undefined, seed?: string | null): AvatarId {
  return isAvatarId(avatar) ? avatar : fallbackAvatarId(seed)
}

/** Возвращает URL SVG-ассета для выбранного или запасного аватара. */
export function avatarUrl(avatar: string | null | undefined, seed?: string | null): string {
  return BY_ID.get(resolvedAvatarId(avatar, seed))!
}

/** Возвращает цвет акцента для аватара по его номеру. */
export function avatarTone(avatar: string | null | undefined, seed?: string | null): string {
  const id = resolvedAvatarId(avatar, seed)
  return TONES[(Number(id.slice(-2)) - 1) % TONES.length]!
}

/** Выбирает случайный аватар из предустановленного набора. */
export function randomAvatarId(): AvatarId {
  return AVATARS[Math.floor(Math.random() * AVATARS.length)]!.id
}

/** Читает сохранённый аватар из localStorage; вне браузера или при ошибке возвращает null. */
export function readStoredAvatar(): AvatarId | null {
  if (typeof window === 'undefined') return null
  try {
    const value = window.localStorage.getItem(AVATAR_STORAGE_KEY)
    return isAvatarId(value) ? value : null
  } catch { return null }
}

/** Сохраняет выбранный аватар в localStorage, игнорируя недоступность хранилища. */
export function storeAvatar(id: AvatarId) {
  if (typeof window === 'undefined') return
  try { window.localStorage.setItem(AVATAR_STORAGE_KEY, id) } catch { /* localStorage may be unavailable */ }
}
