package ma.shs.app.data

import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response
import javax.inject.Inject

class FakeAuthRepository @Inject constructor() : AuthRepository {

    override suspend fun login(email: String, password: String): UserDto? {
        delay(400)
        if (password != "password123") {
            val body = """{"code":"INVALID_CREDENTIALS","message":"Identifiants invalides"}"""
                .toResponseBody("application/json".toMediaType())
            throw HttpException(Response.error<Any>(401, body))
        }
        return UserDto(id = "fake-1", email = email, fullName = "Étudiant Test", activeSpace = "TENANT")
    }

    override suspend fun register(
        fullName: String, email: String, password: String, phone: String?
    ): UserDto? {
        delay(400)
        return UserDto(id = "fake-2", email = email, fullName = fullName, activeSpace = "TENANT")
    }

    override suspend fun logout() {
        delay(100)
    }
}