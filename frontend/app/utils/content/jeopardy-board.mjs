// Rows align prices across categories and retain multiple questions at the same price.
export function boardRows(categories) {
  const prices = [...new Set(categories.flatMap(category => category.questions.map(question => question.points)))].sort((a, b) => a - b)
  return prices.flatMap(points => Array.from({ length: Math.max(...categories.map(category => category.questions.filter(question => question.points === points).length)) }, (_, index) => ({ points, index })))
}

export function boardQuestion(category, row) {
  return category.questions.filter(question => question.points === row.points)[row.index]
}
