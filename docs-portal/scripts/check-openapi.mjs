// Validates the committed OpenAPI snapshot used to build the documentation portal.
// Fails when an operation has no summary/description or when the snapshot is empty.
import fs from 'node:fs'
import path from 'node:path'

const openApiPath = process.argv[2] || 'snapshots/0.0.1/openapi.json'
const spec = JSON.parse(fs.readFileSync(path.resolve(openApiPath), 'utf8'))
const problems = []
const operations = []

for (const [route, methods] of Object.entries(spec.paths ?? {})) {
  for (const [method, operation] of Object.entries(methods)) {
    if (!['get', 'post', 'put', 'patch', 'delete'].includes(method)) continue
    const id = `${method.toUpperCase()} ${route}`
    operations.push(id)
    if (!operation.summary?.trim()) problems.push(`${id}: missing summary`)
    if (!operation.description?.trim()) problems.push(`${id}: missing description`)
    if (!operation.responses || !Object.keys(operation.responses).length) problems.push(`${id}: missing responses`)
  }
}

if (operations.length === 0) problems.push('no operations in OpenAPI snapshot')
const ids = new Set()
for (const op of operations) {
  // operationId uniqueness is checked when present
  const route = op.split(' ')[1]
  const method = op.split(' ')[0].toLowerCase()
  const operationId = spec.paths?.[route]?.[method]?.operationId
  if (operationId) {
    if (ids.has(operationId)) problems.push(`duplicate operationId: ${operationId}`)
    ids.add(operationId)
  }
}

if (problems.length) {
  console.error(`OpenAPI check failed (${problems.length} problems):`)
  for (const problem of problems.slice(0, 80)) console.error(`- ${problem}`)
  process.exit(1)
}
console.log(`OpenAPI check passed: ${operations.length} operations, all with summary/description/responses`)
