import useAppAuth from "~/composables/auth/useAppAuth"

/**
 * Middleware гостевых экранов входа и регистрации: уже авторизованного
 * пользователя перенаправляет на главную, а при сбое проверки сессии отдаёт 503.
 */
export default defineNuxtRouteMiddleware(async () => {

  const { status, ensureInitialized } = useAppAuth()

  try {
    await ensureInitialized()
  }
  catch (error) {
    console.error(error)

    throw createError({
      statusCode: 503
    })
  }

  if (status.value === 'authenticated') {
    return navigateTo('/')
  }
})
