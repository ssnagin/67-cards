// Глобальная тема Nuxt UI под ретро-палитру проекта (шкалы цветов — в tailwind.config.ts).
export default defineAppConfig({
  ui: {
    primary: 'terracotta',
    gray: 'navy',
    button: {
      rounded: 'rounded-xl',
      font: 'font-semibold',
      default: { size: 'md', color: 'primary', variant: 'solid' },
      color: {
        primary: {
          solid: 'shadow-retro-sm ring-1 ring-inset ring-terracotta-700/30 bg-terracotta-500 text-white hover:-translate-y-0.5 hover:bg-terracotta-600 hover:shadow-retro active:translate-y-0 active:shadow-none transition-all duration-150 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:translate-y-0 disabled:shadow-none',
          outline: 'ring-1 ring-inset ring-divider bg-surface text-content hover:-translate-y-0.5 hover:bg-peach-100 hover:shadow-retro-sm active:translate-y-0 transition-all duration-150 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus disabled:translate-y-0',
          ghost: 'text-content hover:bg-raised focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus',
          soft: 'bg-terracotta-50 text-terracotta-700 hover:bg-terracotta-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus',
          link: 'text-link underline decoration-2 underline-offset-4 hover:text-teal-600 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus',
        },
        red: {
          solid: 'shadow-retro-sm bg-danger text-white hover:brightness-110 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus',
          outline: 'ring-1 ring-inset ring-danger bg-surface text-danger hover:bg-danger hover:text-white focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus',
          ghost: 'text-danger hover:bg-red-50 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-focus',
        },
      },
    },
    input: {
      rounded: 'rounded-xl',
      color: {
        white: {
          solid: 'bg-surface ring-2 ring-inset ring-divider text-content placeholder:text-muted/70 hover:ring-navy-300 focus:ring-2 focus:ring-teal-500 focus-visible:outline-none',
        },
      },
    },
    textarea: {
      rounded: 'rounded-xl',
      color: {
        white: {
          solid: 'bg-surface ring-2 ring-inset ring-divider text-content placeholder:text-muted/70 hover:ring-navy-300 focus:ring-2 focus:ring-teal-500 focus-visible:outline-none',
        },
      },
    },
    select: {
      rounded: 'rounded-xl',
      color: {
        white: {
          solid: 'bg-surface ring-2 ring-inset ring-divider text-content hover:ring-navy-300 focus:ring-2 focus:ring-teal-500 focus-visible:outline-none',
        },
      },
    },
    selectMenu: {
      background: '!bg-surface',
      ring: '!ring-2 !ring-divider',
      rounded: 'rounded-control',
      shadow: 'shadow-retro-lg',
      padding: 'p-1.5',
      input: 'sticky -top-1 z-10 -mx-1 -mt-1 mb-1.5 block w-[calc(100%+0.5rem)] rounded-control border-0 border-b-2 !border-divider !bg-surface px-3 py-2 text-sm !text-content placeholder:!text-muted focus:outline-none focus:ring-0',
      empty: 'px-2 py-1.5 text-sm text-muted',
      default: {
        empty: { label: 'Ничего не найдено' },
        optionEmpty: { label: 'Ничего не найдено по «{query}»' },
      },
      option: {
        rounded: 'rounded-control',
        padding: 'px-2.5 py-2',
        color: 'text-content',
        active: 'bg-raised text-content',
        selected: 'pe-7 font-semibold text-brand-primary',
        disabled: 'cursor-not-allowed opacity-50',
        empty: 'px-2.5 py-1.5 text-sm text-muted',
        selectedIcon: {
          base: 'h-4 w-4 shrink-0 text-brand-primary',
        },
      },
    },
    modal: {
      rounded: 'rounded-card',
      background: 'bg-surface',
      shadow: 'shadow-retro-lg',
    },
    card: {
      rounded: 'rounded-card',
      background: 'bg-surface',
      shadow: 'shadow-retro',
      ring: 'ring-1 ring-divider',
    },
  },
})
