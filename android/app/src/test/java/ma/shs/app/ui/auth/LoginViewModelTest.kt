package ma.shs.app.ui.auth

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ma.shs.app.common.ApiErrorCode
import ma.shs.app.data.AuthRepository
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

    private val auth = mockk<AuthRepository>()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `connexion reussie envoie LoggedIn`() = runTest {
        coEvery { auth.login("a@b.ma", "password1") } returns null
        val vm = LoginViewModel(auth)

        vm.submit("a@b.ma", "password1")

        assertEquals(LoginEvent.LoggedIn, vm.events.first())
        assertFalse(vm.state.value.loading)
        assertEquals(LoginBanner.NONE, vm.state.value.banner)
    }

    @Test
    fun `mauvais identifiants affichent le bandeau INVALID_CREDENTIALS`() = runTest {
        val body = """{"code":"INVALID_CREDENTIALS","message":"x"}""".toResponseBody("application/json".toMediaType())
        coEvery { auth.login(any(), any()) } throws HttpException(Response.error<Any>(401, body))
        val vm = LoginViewModel(auth)

        vm.submit("a@b.ma", "password1")

        assertEquals(LoginBanner.INVALID_CREDENTIALS, vm.state.value.banner)
        assertFalse(vm.state.value.loading)
    }

    @Test
    fun `hors-ligne affiche une erreur reseau`() = runTest {
        coEvery { auth.login(any(), any()) } throws IOException("no network")
        val vm = LoginViewModel(auth)

        vm.submit("a@b.ma", "password1")

        assertEquals(LoginBanner.OTHER_ERROR, vm.state.value.banner)
        assertEquals(ApiErrorCode.NETWORK, vm.state.value.error?.code)
    }
}