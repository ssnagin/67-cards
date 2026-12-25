import { defineConfig } from 'vitepress'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const docsRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')

function sidebarFrom(dir: string, prefix: string) {
  const full = path.join(docsRoot, dir)
  if (!fs.existsSync(full)) return []
  const files = fs.readdirSync(full).filter((file) => file.endsWith('.md') && !file.startsWith('index.') && file !== 'README.md').sort()
  return files.map((file) => ({
    text: file.replace(/\.md$/, '').replace(/[-_]/g, ' '),
    link: `${prefix}/${file.replace(/\.md$/, '')}`
  }))
}

const versionLinks = [
  { text: '0.0.1', link: '/' }
]

export default defineConfig({
  title: '67 Cards Docs',
  description: 'Документация проекта 67 Cards: API, backend, frontend, архитектура и гайды',
  base: process.env.DOCS_BASE || '/',
  cleanUrls: true,
  lastUpdated: false,
  head: [
    ['link', { rel: 'icon', href: '/favicon.svg' }]
  ],
  themeConfig: {
    nav: [
      { text: 'Руководство', link: '/guide/' },
      { text: 'API', link: '/api/' },
      { text: 'Backend', link: '/guide/backend' },
      { text: 'Frontend', link: '/frontend/' },
      { text: 'Wiki', link: '/wiki/' },
      { text: 'Версии', items: versionLinks }
    ],
    sidebar: [
      {
        text: 'Руководство',
        items: [
          { text: 'О проекте', link: '/guide/' },
          { text: 'Быстрый старт', link: '/guide/quickstart' },
          { text: 'Архитектура', link: '/guide/architecture' },
          { text: 'Backend и Javadoc', link: '/guide/backend' },
          { text: 'Frontend и TypeDoc', link: '/guide/frontend' },
          { text: 'Развёртывание и эксплуатация', link: '/guide/operations' }
        ]
      },
      {
        text: 'REST API',
        items: [
          { text: 'Обзор', link: '/api/' },
          ...sidebarFrom('api', '/api')
        ]
      },
      {
        text: 'Frontend API',
        items: [
          { text: 'Обзор TypeDoc', link: '/frontend/' },
          { text: 'Vue-компоненты', link: '/frontend/vue/' }
        ]
      },
      {
        text: 'Wiki',
        items: [{ text: 'Все разделы', link: '/wiki/' }]
      }
    ],
    search: { provider: 'local' },
    outline: { level: [2, 3] },
    socialLinks: [{ icon: 'github', link: 'https://github.com/ssnagin/67-cards' }],
    footer: {
      message: 'Документация 67 Cards',
      copyright: '© 67 Cards'
    }
  }
})
