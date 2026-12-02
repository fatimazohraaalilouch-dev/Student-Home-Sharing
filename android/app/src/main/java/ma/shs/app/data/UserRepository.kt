package ma.shs.app.data

/** Préférences du compte envoyées au serveur (PATCH /me). */
interface UserRepository {
    suspend fun saveLanguage(code: String)
}

class ApiUserRepository(private val api: UserApi) : UserRepository {
    override suspend fun saveLanguage(code: String) {
        api.update(UserUpdateDto(preferredLanguage = code))
    }
}
