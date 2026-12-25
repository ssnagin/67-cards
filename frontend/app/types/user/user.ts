/**
 * Профиль пользователя 67 Cards, возвращаемый API.
 * Поле `role` определяет права (например, ведущий); `description` — о себе.
 */
export type User = {
    id: number,
    username: string,
    email: string,
    role: string,
    description: string
}
