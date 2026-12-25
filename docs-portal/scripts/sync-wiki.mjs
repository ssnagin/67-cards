// Copies curated project documentation into the portal wiki and rewrites links that point
// outside of the docs tree to GitHub blob URLs.
import fs from 'node:fs'
import path from 'node:path'

const REPO = 'https://github.com/ssnagin/67-cards/blob/docs/'

export function syncWiki({ repoRoot, docsDir }) {
  const wikiDir = path.join(docsDir, 'wiki')
  fs.rmSync(wikiDir, { recursive: true, force: true })
  fs.mkdirSync(wikiDir, { recursive: true })

  const sources = []
  for (const file of ['HANDBOOK.md', 'DOCKER.md', 'DEEPSEEK_DOCUMENTATION_REPORT.md', path.join('api', 'README.md')]) {
    const full = path.join(repoRoot, 'docs', file)
    if (fs.existsSync(full)) sources.push({ full, rel: file })
  }
  for (const sub of ['architecture', 'design', 'ER']) {
    const dir = path.join(repoRoot, 'docs', sub)
    if (!fs.existsSync(dir)) continue
    for (const entry of fs.readdirSync(dir)) {
      if (!entry.endsWith('.md')) continue
      sources.push({ full: path.join(dir, entry), rel: path.join(sub, entry) })
    }
  }

  const copied = new Set(sources.map(({ rel }) => rel.split(path.sep).join('/')))
  for (const { full, rel } of sources) {
    const content = fs.readFileSync(full, 'utf8')
    const rewritten = rewriteLinks(content, rel, copied)
    const target = path.join(wikiDir, rel)
    fs.mkdirSync(path.dirname(target), { recursive: true })
    fs.writeFileSync(target, rewritten)
  }

  // Landing page for wiki section with grouped links.
  const groups = new Map()
  for (const { rel } of sources) {
    const group = rel.includes(path.sep) ? rel.split(path.sep)[0] : 'Основное'
    if (!groups.has(group)) groups.set(group, [])
    groups.get(group).push(rel)
  }
  const lines = ['# Wiki проекта', '', 'Материалы из каталога `docs/` репозитория.', '']
  for (const [group, files] of [...groups.entries()].sort(([a], [b]) => a.localeCompare(b))) {
    lines.push(`## ${group}`, '')
    for (const rel of files.sort()) {
      const title = titleOf(path.join(wikiDir, rel)) || rel
      const link = rel.split(path.sep).join('/').replace(/\.md$/, '')
      lines.push(`- [${title}](/wiki/${link})`)
    }
    lines.push('')
  }
  fs.writeFileSync(path.join(wikiDir, 'index.md'), lines.join('\n'))
  return sources.length
}

function titleOf(file) {
  const first = fs.readFileSync(file, 'utf8').split('\n').find((line) => line.startsWith('# '))
  return first ? first.slice(2).trim() : ''
}

function rewriteLinks(content, rel, copied) {
  const sourceRel = rel.split(path.sep).join('/')
  const sourceDir = path.posix.dirname(sourceRel)
  return content.replace(/(\]\()([^)\s]+)(\))/g, (match, open, target, close) => {
    if (/^(https?:|mailto:|#)/.test(target)) return match
    const hashIndex = target.indexOf('#')
    const hash = hashIndex >= 0 ? target.slice(hashIndex) : ''
    const rawPath = hashIndex >= 0 ? target.slice(0, hashIndex) : target
    if (!rawPath) return match
    const docsRel = path.posix.normalize(path.posix.join(sourceDir, rawPath))
    if (docsRel.startsWith('..')) {
      const repoPath = path.posix.normalize(path.posix.join('docs', docsRel)).replace(/^\.\.\//, '')
      return `${open}${REPO}${repoPath}${hash}${close}`
    }
    const clean = docsRel.replace(/\/$/, '')
    if (copied.has(clean)) return match
    if (copied.has(clean + '.md')) return `${open}${clean}.md${hash}${close}`
    // Link points to docs content not included in wiki: open it on GitHub.
    const isDir = clean === '' || [...copied].some((item) => item.startsWith(clean + '/'))
    const existsAsDir = !clean.includes('.')
    return `${open}${REPO}${isDir || existsAsDir ? 'tree' : 'blob'}/docs/${clean}${hash}${close}`
  })
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const repoRoot = path.resolve(process.argv[2] || '.')
  const docsDir = path.resolve(process.argv[3] || path.join(repoRoot, 'docs-portal', 'docs'))
  console.log(`Wiki files copied: ${syncWiki({ repoRoot, docsDir })}`)
}
