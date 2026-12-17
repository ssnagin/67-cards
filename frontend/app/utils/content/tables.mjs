// Preserve every other block and its order when inserting or editing a table.
export function setTable(blocks, index, rows) {
  const result = [...blocks]
  if (index >= 0 && result[index]?.type !== 'table') throw new Error('missing-table')
  const old = index >= 0 ? result[index] : undefined
  const data = old?.data && typeof old.data === 'object' && !Array.isArray(old.data) ? old.data : {}
  const table = { ...old, type: 'table', data: { ...data, rows: rows.map(row => [...row]) } }
  if (index < 0) result.push(table)
  else result[index] = table
  return result
}
