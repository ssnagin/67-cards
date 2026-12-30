// Generates static Markdown API pages from an OpenAPI 3 JSON snapshot.
// Keeps the portal build offline and deterministic: no running backend is needed.
import fs from 'node:fs'
import path from 'node:path'

export function generateOpenApiPages({ openApiPath, outputDir, base = '/' }) {
  const spec = JSON.parse(fs.readFileSync(openApiPath, 'utf8'))
  fs.mkdirSync(outputDir, { recursive: true })
  for (const entry of fs.readdirSync(outputDir)) {
    if (entry.endsWith('.md')) fs.rmSync(path.join(outputDir, entry))
  }

  const tagMap = new Map()
  for (const tag of spec.tags ?? []) tagMap.set(tag.name, { name: tag.name, description: tag.description ?? '', operations: [] })
  for (const [route, methods] of Object.entries(spec.paths ?? {})) {
    for (const [method, operation] of Object.entries(methods)) {
      if (!['get', 'post', 'put', 'patch', 'delete'].includes(method)) continue
      const names = operation.tags?.length ? operation.tags : ['Служебное']
      for (const name of names) {
        if (!tagMap.has(name)) tagMap.set(name, { name, description: '', operations: [] })
        tagMap.get(name).operations.push({ route, method, operation })
      }
    }
  }

  const slugify = (text) => text.toLowerCase()
    .replace(/[^a-zа-я0-9]+/gi, '-')
    .replace(/^-+|-+$/g, '')

  const pages = []
  for (const tag of tagMap.values()) {
    if (!tag.operations.length) continue
    const file = `${slugify(tag.name)}.md`
    pages.push({ text: tag.name, link: `/api/${slugify(tag.name)}` })
    const lines = [`# ${tag.name}`, '']
    if (tag.description) lines.push(escapeText(tag.description), '')
    for (const { route, method, operation } of tag.operations) {
      const title = operation.summary || 'Операция'
      const signature = `${method.toUpperCase()} ${route}`
      lines.push(`## ${signature} — ${title}`, '')
      if (operation.operationId) lines.push(`**operationId:** \`${operation.operationId}\``, '')
      if (operation.description) lines.push(escapeText(operation.description), '')
      if (operation.security?.length) {
        const schemes = operation.security.flatMap((item) => Object.keys(item))
        lines.push(`**Авторизация:** ${schemes.includes('bearerAuth') ? 'JWT Bearer (ведущий)' : ''}${schemes.includes('playerToken') ? ' X-Player-Token (игрок)' : ''}`.trim(), '')
      } else {
        lines.push('**Авторизация:** не требуется', '')
      }
      const params = operation.parameters ?? []
      if (params.length) {
        lines.push('### Параметры', '', '| Имя | Где | Обязательный | Описание | Пример |', '|---|---|---|---|---|')
        for (const p of params) {
          lines.push(`| \`${p.name}\` | ${p.in} | ${p.required ? 'да' : 'нет'} | ${escapeCell(p.description ?? '')} | ${escapeCell(stringifyExample(p.example ?? p.schema?.example))} |`)
        }
        lines.push('')
      }
      const body = operation.requestBody
      if (body?.content) {
        lines.push('### Тело запроса', '')
        if (body.description) lines.push(escapeText(body.description), '')
        for (const [type, media] of Object.entries(body.content)) {
          const schema = media.schema
          lines.push(`- \`${type}\`${schema?.$ref ? ` — \`${schema.$ref.split('/').pop()}\`` : ''}`)
          if (media.example) lines.push('', '```json', JSON.stringify(media.example, null, 2), '```')
        }
        lines.push('')
      }
      const responses = operation.responses ?? {}
      if (Object.keys(responses).length) {
        lines.push('### Ответы', '', '| Код | Описание |', '|---|---|')
        for (const [code, response] of Object.entries(responses)) {
          lines.push(`| \`${code}\` | ${escapeCell(response.description ?? '')} |`)
        }
        lines.push('')
      }
      const schemaName = operation.requestBody?.content?.['application/json']?.schema?.$ref?.split('/').pop()
      if (schemaName && spec.components?.schemas?.[schemaName]) {
        lines.push(`Схема запроса: [${schemaName}](/api/schemas#${slugify(schemaName)})`, '')
      }
    }
    fs.writeFileSync(path.join(outputDir, file), lines.join('\n'))
  }

  // Overview page
  const overview = [
    '# REST API',
    '',
    `Спецификация OpenAPI ${spec.info?.version ?? ''}: [openapi.json](${base}api/openapi.json).`,
    '',
    'Аутентификация: защищённые запросы ведущего используют `Authorization: Bearer <accessToken>`,',
    'запросы игрока в лобби — заголовок `X-Player-Token`. Ошибки возвращаются в формате `ErrorResponse`.',
    '',
    '## Разделы',
    '',
    ...pages.map((page) => `- [${page.text}](${page.link})`)
  ]
  fs.writeFileSync(path.join(outputDir, 'index.md'), overview.join('\n') + '\n')

  // Schemas page
  const schemaLines = ['# Схемы данных', '']
  for (const [name, schema] of Object.entries(spec.components?.schemas ?? {}).sort(([a], [b]) => a.localeCompare(b))) {
    schemaLines.push(`## ${name}`, '')
    if (schema.description) schemaLines.push(escapeText(schema.description), '')
    const props = schema.properties ?? {}
    if (Object.keys(props).length) {
      schemaLines.push('| Поле | Тип | Описание | Пример |', '|---|---|---|---|')
      for (const [prop, def] of Object.entries(props)) {
        schemaLines.push(`| \`${prop}\` | \`${typeOf(def)}\` | ${escapeCell(def.description ?? '')} | ${escapeCell(stringifyExample(def.example))} |`)
      }
      schemaLines.push('')
    }
    if (schema.enum) schemaLines.push(`Значения: ${schema.enum.map((v) => `\`${v}\``).join(', ')}`, '')
  }
  fs.writeFileSync(path.join(outputDir, 'schemas.md'), schemaLines.join('\n'))

  return { version: spec.info?.version ?? '', pages }
}

// VitePress compiles markdown as Vue SFC, so raw <placeholders> like <UUID>
// in descriptions would be parsed as unclosed HTML/Vue tags. Escape them.
function escapeText(value) {
  return String(value).replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

function escapeCell(value) {
  return escapeText(value).replace(/\|/g, '\\|').replace(/\n/g, ' ')
}

function stringifyExample(value) {
  if (value === undefined || value === null) return ''
  return typeof value === 'object' ? JSON.stringify(value) : String(value)
}

function typeOf(def) {
  if (!def) return '—'
  if (def.$ref) return def.$ref.split('/').pop()
  if (def.type === 'array') return `${typeOf(def.items)}[]`
  return def.type ?? (def.oneOf ? 'oneOf' : 'object')
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const [,, openApiPath, outputDir] = process.argv
  if (!openApiPath || !outputDir) {
    console.error('Usage: node gen-openapi.mjs <openapi.json> <output-dir>')
    process.exit(1)
  }
  console.log(JSON.stringify(generateOpenApiPages({ openApiPath, outputDir })))
}
