// Generates Markdown reference pages for Vue SFCs from their JSDoc comments.
// TypeDoc's typedoc-plugin-vue only improves display of defineComponent variables and does not
// parse Single File Components, so this script is the documented fallback for component docs.
import fs from 'node:fs'
import path from 'node:path'

function cleanComment(comment) {
  return comment
    .replace(/^\/\*\*?/, '')
    .replace(/\*\/$/, '')
    .split('\n')
    .map((line) => line.replace(/^\s*\*\s?/, '').trim())
    .filter(Boolean)
    .join(' ')
    .replace(/\s+/g, ' ')
    .trim()
}

function escapeCell(value) {
  return String(value ?? '').replace(/\|/g, '\\|').replace(/\s+/g, ' ').trim()
}

function findMatchingAngle(script, start) {
  let depth = 0
  let quote = null
  for (let i = start; i < script.length; i++) {
    const c = script[i]
    if (quote) {
      if (c === '\\') i++
      else if (c === quote) quote = null
      continue
    }
    if (c === "'" || c === '"' || c === '`') {
      quote = c
      continue
    }
    if (c === '<') depth++
    else if (c === '>') {
      if (script[i - 1] === '=') continue
      depth--
      if (depth === 0) return i
    }
  }
  return -1
}

function extractDefineBody(script, name) {
  const match = new RegExp(`\\b${name}\\s*<`).exec(script)
  if (!match) return ''
  const open = match.index + match[0].length - 1
  const close = findMatchingAngle(script, open)
  return close > open ? script.slice(open + 1, close) : ''
}

function parseMembers(body) {
  const members = []
  let comment = ''
  let commentOpen = false
  let depth = 0
  for (const rawLine of body.split('\n')) {
    const line = rawLine.trim()
    if (commentOpen) {
      comment += '\n' + line
      if (line.includes('*/')) {
        commentOpen = false
        comment = cleanComment(comment)
      }
      continue
    }
    if (line.startsWith('/**')) {
      if (line.includes('*/')) {
        comment = cleanComment(line)
      } else {
        comment = line
        commentOpen = true
      }
      continue
    }
    if (!line || line.startsWith('//')) continue
    const before = depth
    depth += (line.match(/[\{[(<]/g) ?? []).length
    depth -= (line.match(/[\}\]>)]/g) ?? []).length
    if (before !== 0) continue
    let match = /^['"]?([A-Za-z_$][\w$:-]*)['"]?\s*:\s*\[(.*)\]\s*$/.exec(line)
    if (match) {
      members.push({ name: match[1], detail: match[2].trim(), description: comment })
      comment = ''
      continue
    }
    match = /^\(\s*(?:e|event)\s*:\s*['"]([^'"]+)['"](.*?)\)\s*:\s*(.*)$/.exec(line)
    if (match) {
      const payload = match[3] && match[3] !== 'void' ? match[3].trim() : match[2].replace(/^,\s*/, '').trim()
      members.push({ name: match[1], detail: payload || '—', description: comment })
      comment = ''
      continue
    }
    match = /^([A-Za-z_$][\w$]*)\??\s*:\s*(.+)$/.exec(line)
    if (match) {
      members.push({ name: match[1], detail: match[2].replace(/[,;]\s*$/, '').trim(), description: comment })
      comment = ''
    }
  }
  return members
}

function parseSlots(template) {
  const names = new Set()
  for (const match of template.matchAll(/<slot\b([^>]*)>/g)) {
    const name = /\bname\s*=\s*["']([^"']+)["']/.exec(match[1])
    names.add(name ? name[1] : 'default')
  }
  return [...names]
}

function parseSectionComments(template) {
  return [...template.matchAll(/<!--([\s\S]*?)-->/g)]
    .map((match) => cleanComment(match[1]).replace(/^\/\*+|\*\/$/g, '').trim())
    .filter(Boolean)
}

function roleComment(script) {
  const match = /\/\*[\s\S]*?\*\//.exec(script)
  if (match) return cleanComment(match[0])
  const line = /^\s*\/\/\s*(.+)$/m.exec(script)
  return line ? line[1].trim() : ''
}

function renderPage(file, relativePath) {
  const source = fs.readFileSync(file, 'utf8')
  const script = /<script[^>]*>([\s\S]*?)<\/script>/.exec(source)?.[1] ?? ''
  const template = /<template[^>]*>([\s\S]*?)<\/template>/.exec(source)?.[1] ?? ''
  const props = parseMembers(extractDefineBody(script, 'defineProps'))
  const emits = parseMembers(extractDefineBody(script, 'defineEmits'))
  const slots = parseSlots(template)
  const sections = parseSectionComments(template)
  const title = path.basename(file, '.vue')
  const lines = [`# ${title}`, '', `Файл: \`frontend/app/${relativePath.split(path.sep).join('/')}\``, '']
  const role = roleComment(script)
  if (role) lines.push(role, '')
  if (props.length) {
    lines.push('## Props', '', '| Prop | Тип | Назначение |', '|---|---|---|')
    for (const prop of props) lines.push(`| \`${escapeCell(prop.name)}\` | \`${escapeCell(prop.detail)}\` | ${escapeCell(prop.description) || '—'} |`)
    lines.push('')
  }
  if (emits.length) {
    lines.push('## Emits', '', '| Событие | Payload | Назначение |', '|---|---|---|')
    for (const emit of emits) lines.push(`| \`${escapeCell(emit.name)}\` | \`${escapeCell(emit.detail)}\` | ${escapeCell(emit.description) || '—'} |`)
    lines.push('')
  }
  if (slots.length) {
    lines.push('## Slots', '', ...slots.map((slot) => `- \`${slot}\``), '')
  }
  if (sections.length) {
    lines.push('## Секции шаблона', '', ...sections.map((section) => `- ${section}`), '')
  }
  return lines.join('\n')
}

export function generateVueDocs({ repoRoot, docsDir }) {
  const appDir = path.join(repoRoot, 'frontend', 'app')
  if (!fs.existsSync(appDir)) return 0
  const outputDir = path.join(docsDir, 'frontend', 'vue')
  fs.rmSync(outputDir, { recursive: true, force: true })
  fs.mkdirSync(outputDir, { recursive: true })
  const files = []
  const walk = (dir) => {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, entry.name)
      if (entry.isDirectory()) walk(full)
      else if (entry.name.endsWith('.vue')) files.push(full)
    }
  }
  walk(appDir)
  files.sort()
  const index = ['# Vue-компоненты и страницы', '', 'Справочник сгенерирован из комментариев `.vue`-файлов `frontend/app/**`.', '']
  for (const file of files) {
    const relative = path.relative(appDir, file)
    // VitePress treats any .md with [param] in its path as a dynamic route
    // and demands a sibling [param].paths.ts; strip brackets so generated
    // pages stay plain static pages (the source file name is kept in the page body).
    const slug = (text) => text.replace(/\[(\w+)\]/g, '$1').split(path.sep).join('/')
    const target = path.join(outputDir, slug(relative.replace(/\.vue$/, '.md')))
    fs.mkdirSync(path.dirname(target), { recursive: true })
    fs.writeFileSync(target, renderPage(file, relative) + '\n')
    const link = slug(relative.replace(/\.vue$/, ''))
    index.push(`- [${path.basename(file, '.vue')}](/frontend/vue/${link}) — \`${relative.split(path.sep).join('/')}\``)
  }
  fs.writeFileSync(path.join(outputDir, 'index.md'), index.join('\n') + '\n')
  return files.length
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const repoRoot = path.resolve(process.argv[2] || '.')
  const docsDir = path.resolve(process.argv[3] || path.join(repoRoot, 'docs-portal', 'docs'))
  console.log(`Vue docs generated: ${generateVueDocs({ repoRoot, docsDir })}`)
}
