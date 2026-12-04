// Both typed and displayed arrows separate the two sides of a card.
export function parseCardLine(line) {
  const content = line.replace(/^\t*/, '')
  const separator = /[ \t]*(?:->|→)[ \t]*/.exec(content)
  if (!separator) return [content, '']
  return [content.slice(0, separator.index), content.slice(separator.index + separator[0].length)]
}

export function sameCardLine(left, right) {
  const a = parseCardLine(left)
  const b = parseCardLine(right)
  return a[0] === b[0] && a[1] === b[1]
}
