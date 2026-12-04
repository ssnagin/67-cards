<script setup lang="ts">
const props = defineProps<{ modelValue: string[][]; disabled?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: string[][]] }>()

// Работаем с копией: родитель владеет данными и решает, когда их сохранять.
const rows = computed(() => {
  const width = Math.max(1, ...props.modelValue.map(row => row.length))
  return (props.modelValue.length ? props.modelValue : [[]]).map(row =>
    Array.from({ length: width }, (_, column) => row[column] ?? ''),
  )
})

function updateCell(row: number, column: number, event: Event) {
  const next = rows.value.map(cells => [...cells])
  next[row]![column] = (event.target as HTMLInputElement).value
  emit('update:modelValue', next)
}

function addRow() {
  emit('update:modelValue', [...rows.value.map(row => [...row]), Array(rows.value[0]!.length).fill('')])
}

function removeRow(index: number) {
  if (rows.value.length > 1 && (!rows.value[index]?.some(cell => cell.trim()) || window.confirm('Удалить строку и её содержимое?'))) emit('update:modelValue', rows.value.filter((_, row) => row !== index).map(row => [...row]))
}

function addColumn() {
  emit('update:modelValue', rows.value.map(row => [...row, '']))
}

function removeColumn(index: number) {
  if (rows.value[0]!.length > 1 && (!rows.value.some(row => row[index]?.trim()) || window.confirm('Удалить столбец и его содержимое?'))) emit('update:modelValue', rows.value.map(row => row.filter((_, column) => column !== index)))
}
</script>

<template>
  <div class="space-y-3">
    <div class="overflow-x-auto" tabindex="0" aria-label="Редактор таблицы">
      <table class="border-collapse text-left">
        <caption class="sr-only">Редактирование ячеек таблицы</caption>
        <thead>
          <tr>
            <th v-for="(_, column) in rows[0]" :key="column" scope="col" class="border border-divider p-2 align-top">
              <span class="block text-sm">Столбец {{ column + 1 }}</span>
              <button type="button" :disabled="disabled || rows[0]!.length <= 1" :aria-label="`Удалить столбец ${column + 1}`" class="min-h-11 rounded-control px-2 text-sm text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="removeColumn(column)">Удалить</button>
            </th>
            <th scope="col" class="p-2"><span class="sr-only">Действия со строками</span></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, rowIndex) in rows" :key="rowIndex">
            <td v-for="(cell, column) in row" :key="column" class="border border-divider p-2">
              <input :value="cell" :disabled="disabled" :aria-label="`Строка ${rowIndex + 1}, столбец ${column + 1}`" class="min-h-11 min-w-32 rounded-control border border-divider bg-surface px-2 focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @input="updateCell(rowIndex, column, $event)">
            </td>
            <td class="p-2">
              <button type="button" :disabled="disabled || rows.length <= 1" :aria-label="`Удалить строку ${rowIndex + 1}`" class="min-h-11 rounded-control px-2 text-sm text-link focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="removeRow(rowIndex)">Удалить строку</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <div class="flex flex-wrap gap-2">
      <button type="button" :disabled="disabled" class="min-h-11 rounded-control bg-raised px-3 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="addRow">Добавить строку</button>
      <button type="button" :disabled="disabled" class="min-h-11 rounded-control bg-raised px-3 font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-focus disabled:opacity-50" @click="addColumn">Добавить столбец</button>
    </div>
  </div>
</template>
