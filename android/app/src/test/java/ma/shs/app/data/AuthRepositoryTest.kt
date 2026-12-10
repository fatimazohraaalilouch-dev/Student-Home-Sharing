package ma.shs.app.data

import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

class AuthRepositoryTest {

    private val api = mockk<AuthApi>()
    private val tokens = mockk<TokenStore>(relaxed = true)
    private val repo = AuthRepositoryImpl(api, tokens)

    @Test
    fun `login stocke les jetons`() = runTest {
        coEvery { api.login(any()) } returns AuthTokens("acc", "ref")

        repo.login("a@b.ma", "password1")

        verify { tokens.accessToken = "acc" }
        verify { tokens.refreshToken = "ref" }
    }

    @Test
    fun `register stocke les jetons`() = runTest {
        coEvery { api.register(any()) } returns AuthTokens("acc2", "ref2")

        repo.register("Nom", "a@b.ma", "password1", null)

        verify { tokens.accessToken = "acc2" }
        verify { tokens.refreshToken = "ref2" }
    }

    @Test
    fun `logout efface les jetons meme si le reseau echoue`() = runTest {
        io.mockk.every { tokens.accessToken } returns "acc"
        coEvery { api.logout(any()) } throws IOException("offline")

        repo.logout()

        verify { tokens.clear() }
    }
}