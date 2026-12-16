// @ts-check
import withNuxt from './.nuxt/eslint.config.mjs'

export default withNuxt(
  // Vendored casino scene and Three.js retain their original upstream formatting.
  { ignores: ['app/utils/roulette-scene/**'] },
)
