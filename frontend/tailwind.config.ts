/** @type {import('tailwindcss').Config} */
export default {
  content: [
    "./app/{components,layouts,pages,plugins}/**/*.{js,vue,ts}",
    "./app/app.vue",
    "./app/error.vue",
    "./components/**/*.{js,vue,ts}",
    "./layouts/**/*.vue",
    "./pages/**/*.vue",
    "./plugins/**/*.{js,ts}",
    "./app.vue",
    "./error.vue",
    "./app/app.config.ts",
    "./app.config.ts",
  ],
  theme: {
    extend: {
      // Семантические токены темы — значения в app/assets/css/main.css.
      colors: {
        canvas: 'var(--color-canvas)',
        surface: 'var(--color-surface)',
        raised: 'var(--color-raised)',
        divider: 'var(--color-divider)',
        content: 'var(--color-text)',
        muted: 'var(--color-muted)',
        link: 'var(--color-link)',
        focus: 'var(--color-focus)',
        danger: 'var(--color-danger)',
        warning: 'var(--color-warning)',
        blue: 'var(--color-blue)',
        magenta: 'var(--color-magenta)',
        accent: 'var(--color-accent)',
        brand: {
          primary: 'var(--color-primary)',
          'primary-hover': 'var(--color-primary-hover)',
        },
        // Ретро-палитра: полные шкалы нужны для темы Nuxt UI и утилит Tailwind.
        terracotta: {
          50: '#FDF3EF', 100: '#FAE0D5', 200: '#F4C0AC', 300: '#EE9E83', 400: '#E37B5A',
          500: '#B94B30', 600: '#A03E26', 700: '#85321F', 800: '#6A2819', 900: '#551F14', 950: '#3B130C',
        },
        orange: {
          50: '#FFF5EB', 100: '#FDE7CF', 200: '#FBD0A3', 300: '#F9B473', 400: '#F29849',
          500: '#D97C2B', 600: '#B8651A', 700: '#945013', 800: '#733C0E', 900: '#552A09',
        },
        peach: {
          50: '#FFF9F0', 100: '#FEF1DE', 200: '#FCD6A6', 300: '#F9C588', 400: '#F5B36A', 500: '#E09A52',
        },
        sage: {
          50: '#F1F7F5', 100: '#DFEEEB', 200: '#C2DFDA', 300: '#A0CCC5', 400: '#7BAAA3',
          500: '#5E928B', 600: '#487772', 700: '#385E5A', 800: '#2B4A47', 900: '#203836',
        },
        teal: {
          50: '#EEF8F9', 100: '#D5EEF1', 200: '#A9DCE2', 300: '#75C3CD', 400: '#45A7B4',
          500: '#338E9B', 600: '#2A7480', 700: '#225D67', 800: '#1C4B53', 900: '#163C42',
        },
        navy: {
          50: '#F1F5F8', 100: '#E2EAF0', 200: '#C4D4DF', 300: '#9BB4C6', 400: '#5F84A1',
          500: '#2F628B', 600: '#1C4D71', 700: '#163D5B', 800: '#123049', 900: '#0E2538', 950: '#081826',
        },
        red: {
          50: '#FDF1F0', 100: '#FADCD9', 200: '#F4BBB6', 300: '#EC938C', 400: '#E2685F',
          500: '#C9413A', 600: '#B3261E', 700: '#96201A', 800: '#7A1B16', 900: '#611612',
        },
      },
      fontFamily: {
        sans: ['Golos Text', 'Onest', 'sans-serif'],
        display: ['Russo One', 'Unbounded', 'sans-serif'],
      },
      borderRadius: {
        control: 'var(--radius-control)',
        card: '1.25rem',
      },
      boxShadow: {
        retro: '0 4px 0 rgba(28, 77, 113, 0.16)',
        'retro-sm': '0 2px 0 rgba(28, 77, 113, 0.14)',
        'retro-lg': '0 8px 0 rgba(28, 77, 113, 0.16), 0 18px 30px -18px rgba(28, 77, 113, 0.35)',
        'retro-hover': '0 7px 0 rgba(28, 77, 113, 0.2), 0 16px 26px -16px rgba(28, 77, 113, 0.4)',
      },
      keyframes: {
        'fade-up': {
          '0%': { opacity: '0', transform: 'translateY(10px)' },
          '100%': { opacity: '1', transform: 'translateY(0)' },
        },
        'pop-in': {
          '0%': { opacity: '0', transform: 'scale(0.96)' },
          '100%': { opacity: '1', transform: 'scale(1)' },
        },
        shimmer: {
          '0%': { backgroundPosition: '-200% 0' },
          '100%': { backgroundPosition: '200% 0' },
        },
      },
      animation: {
        'fade-up': 'fade-up 280ms ease-out both',
        'pop-in': 'pop-in 180ms ease-out both',
        shimmer: 'shimmer 1.4s linear infinite',
      },
    },
  },
  plugins: [],
}
