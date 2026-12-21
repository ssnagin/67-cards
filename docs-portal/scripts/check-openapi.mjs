// Validates the committed OpenAPI snapshot used to build the documentation portal.
// Fails when operations, parameters, request bodies or DTO schemas lose descriptions/examples.
import fs from 'node:fs'
import path from 'node:path'

const openApiPath = process.argv[2] || 'snapshots/0.0.1/openapi.json'
const spec = JSON.parse(fs.readFileSync(path.resolve(openApiPath), 'utf8'))
const problems = []
const operations = []

const methods = ['get', 'post', 'put', 'patch', 'delete', 'head', 'options', 'trace']
const hasExample = (value) => value?.example !== undefined || (value?.examples && Object.keys(value.examples).length > 0)
const isScalarSchema = (schema) => {
  if (!schema || schema.$ref || schema.type === 'array' || schema.type === 'object') return false
  return Boolean(schema.type && ['string', 'integer', 'number', 'boolean'].includes(schema.type))
}

for (const [route, routeMethods] of Object.entries(spec.paths ?? {})) {
  for (const [method, operation] of Object.entries(routeMethods)) {
    if (!methods.includes(method)) continue
    const id = `${method.toUpperCase()} ${route}`
    operations.push({ id, method, route, operation })
    if (!operation.summary?.trim()) problems.push(`${id}: missing summary`)
    if (!operation.description?.trim()) problems.push(`${id}: missing description`)
    if (!operation.responses || !Object.keys(operation.responses).length) problems.push(`${id}: missing responses`)
    if (!operation.operationId?.trim()) problems.push(`${id}: missing operationId`)

    for (const parameter of operation.parameters ?? []) {
      const pname = `${id} parameter ${parameter.name || '<unnamed>'}/${parameter.in || '?'}`
      if (!parameter.name) problems.push(`${pname}: missing name`)
      if (!parameter.in) problems.push(`${pname}: missing location`)
      if (!parameter.description?.trim()) problems.push(`${pname}: missing description`)
      if (!parameter.schema) problems.push(`${pname}: missing schema`)
      if (!hasExample(parameter)) problems.push(`${pname}: missing example`)
      if (parameter.schema && isScalarSchema(parameter.schema) && !hasExample(parameter.schema) && !hasExample(parameter)) {
        problems.push(`${pname}: missing schema example`)
      }
    }

    const requestBody = operation.requestBody
    if (requestBody) {
      if (!requestBody.description?.trim()) problems.push(`${id}: requestBody missing description`)
      const content = requestBody.content ?? {}
      if (!Object.keys(content).length) problems.push(`${id}: requestBody missing content`)
      for (const [mediaType, media] of Object.entries(content)) {
        if (!media.schema) problems.push(`${id} requestBody ${mediaType}: missing schema`)
        if (mediaType === 'application/json' && !hasExample(media)) {
          problems.push(`${id} requestBody ${mediaType}: missing example`)
        }
      }
    }

    for (const requirement of operation.security ?? []) {
      for (const scheme of Object.keys(requirement)) {
        if (!spec.components?.securitySchemes?.[scheme]) {
          problems.push(`${id}: unknown security scheme ${scheme}`)
        }
      }
    }
  }
}

if (operations.length === 0) problems.push('no operations in OpenAPI snapshot')
const ids = new Set()
for (const { id, operation } of operations) {
  if (operation.operationId) {
    if (ids.has(operation.operationId)) problems.push(`duplicate operationId: ${operation.operationId}`)
    ids.add(operation.operationId)
  }
}

const securitySchemes = spec.components?.securitySchemes ?? {}
for (const required of ['bearerAuth', 'playerToken']) {
  if (!securitySchemes[required]) problems.push(`missing security scheme: ${required}`)
}

const schemas = spec.components?.schemas ?? {}
if (!Object.keys(schemas).length) problems.push('no component schemas')
for (const [name, schema] of Object.entries(schemas)) {
  if (!schema.description?.trim()) problems.push(`schema ${name}: missing description`)
  for (const [propertyName, property] of Object.entries(schema.properties ?? {})) {
    const pname = `schema ${name}.${propertyName}`
    if (!property.description?.trim()) problems.push(`${pname}: missing description`)
    if (isScalarSchema(property) && !hasExample(property)) problems.push(`${pname}: missing example`)
  }
}

if (problems.length) {
  console.error(`OpenAPI check failed (${problems.length} problems):`)
  for (const problem of problems.slice(0, 120)) console.error(`- ${problem}`)
  if (problems.length > 120) console.error(`... and ${problems.length - 120} more`)
  process.exit(1)
}
console.log(`OpenAPI check passed: ${operations.length} operations, ${Object.keys(schemas).length} schemas with descriptions/examples`)
