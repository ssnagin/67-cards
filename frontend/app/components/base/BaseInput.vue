<script setup lang="ts">
defineOptions({ inheritAttrs: false })

const model = defineModel<string>({ required: true })

// Поле ввода в ретро-теме: высота 48 px, светлая поверхность, тёплая рамка 2 px.
// Лейбл и подсказки рендерит родитель — здесь только сам input + опциональный слот справа
// (например, кнопка «показать пароль»).
</script>

<template>
  <div class="group relative">
    <input
      v-model="model"
      v-bind="$attrs"
      class="retro-field min-h-12 pr-11"
    >
    <div v-if="$slots.trailing" class="absolute inset-y-0 right-0 flex items-center pr-1">
      <slot name="trailing" />
    </div>
  </div>
</template>
