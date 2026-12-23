// Simple post-build link checker for the generated static portal.
import fs from 'node:fs'
import path from 'node:path'

const dist = path.resolve(process.argv[2] || 'docs/.vitepress/dist')
if (!fs.existsSync(dist)) {
  console.error(`Dist directory not found: ${dist}`)
  process.exit(1)
}

const htmlFiles = []
function walk(dir) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (entry.isDirectory()) walk(full)
    else if (entry.name.endsWith('.html')) htmlFiles.push(full)
  }
}
walk(dist)

let checked = 0
const broken = []
for (const file of htmlFiles) {
  const html = fs.readFileSync(file, 'utf8')
  for (const match of html.matchAll(/(?:href|src)="([^"]+)"/g)) {
    const raw = match[1]
    if (/^(https?:|mailto:|tel:|javascript:|#|data:)/.test(raw)) continue
    const url = raw.split('#')[0].split('?')[0]
    if (!url || !url.startsWith('/')) continue
    let rel = decodeURIComponent(url.split('/').filter(Boolean).join('/'))
    const candidates = [
      path.join(dist, rel),
      path.join(dist, rel, 'index.html'),
      path.join(dist, `${rel}.html`)
    ]
    checked++
    if (!candidates.some((candidate) => fs.existsSync(candidate))) {
      broken.push({ file: path.relative(dist, file), link: raw })
    }
  }
}

if (broken.length) {
  console.error(`Broken links: ${broken.length}`)
  for (const item of broken.slice(0, 40)) console.error(`- ${item.file}: ${item.link}`)
  process.exit(1)
}
console.log(`Link check passed: ${htmlFiles.length} HTML files, ${checked} internal links`)
