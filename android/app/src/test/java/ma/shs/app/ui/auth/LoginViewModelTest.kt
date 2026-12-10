package ma.shs.app.ui.auth

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.data.AuthApi
import ma.shs.app.data.AuthTokens
import ma.shs.app.data.LoginRequest
import ma.shs.app.data.TokenStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    private val api = mockk<AuthApi>()
    private val tokens = mockk<TokenStore>(relaxed = true)
    private lateinit var vm: LoginViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        vm = LoginViewModel(api, tokens)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `e-mail invalide : pas d'appel réseau`() {
        vm.submit("pas-un-email", "secret")

        assertEquals(true, vm.state.value.emailError)
        coVerify(exactly = 0) { api.login(any()) }
    }

    @Test
    fun `connexion réussie : jetons enregistrés et événement envoyé`() = runTest {
        coEvery { api.login(LoginRequest("salma@exemple.ma", "secret")) } returns AuthTokens("acc", "ref")

        vm.submit(" salma@exemple.ma ", "secret")

        assertEquals(LoginEvent.LoggedIn, vm.events.first())
        verify { tokens.accessToken = "acc" }
        verify { tokens.refreshToken = "ref" }
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `401 : bandeau identifiants invalides`() {
        val body = "{}".toResponseBody("application/json".toMediaType())
        coEvery { api.login(any()) } throws HttpException(Response.error<Any>(401, body))

        vm.submit("salma@exemple.ma", "mauvais")

        assertEquals(LoginBanner.INVALID_CREDENTIALS, vm.state.value.banner)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `pas de réseau : bandeau d'erreur générique`() {
        coEvery { api.login(any()) } throws IOException("hors ligne")

        vm.submit("salma@exemple.ma", "secret")

        assertEquals(LoginBanner.OTHER_ERROR, vm.state.value.banner)
        assertEquals(ApiErrorCode.NETWORK, vm.state.value.error?.code)
    }

    @Test
    fun `session expirée : variante de reconnexion`() {
        vm.start(sessionExpired = true)

        assertEquals(LoginBanner.SESSION_EXPIRED, vm.state.value.banner)
        assertEquals(true, vm.state.value.reconnect)
    }
}
