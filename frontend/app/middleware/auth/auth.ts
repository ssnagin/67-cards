import useAppAuth from '~/composables/auth/useAppAuth'

/**
 * Глобальный middleware защищённых маршрутов: проверяет сессию аккаунта
 * и перенаправляет неавторизованного пользователя на страницу входа.
 * При недоступности проверки сессии возвращает ошибку 503.
 */
export default defineNuxtRouteMiddleware(async () => {

    const { status, ensureInitialized } = useAppAuth()

    try {

        // Проверка на доступ к серверу
        await ensureInitialized()
    } catch {
        
        throw createError({
            statusCode: 503
        })
    }

    if (status.value === 'unauthenticated') {
        return navigateTo('/auth/login')
    }
})
