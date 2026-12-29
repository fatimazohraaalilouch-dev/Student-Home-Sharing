package ma.shs.app.data.messaging

import androidx.room.Room
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MessageDraftRepositoryTest {
    private lateinit var database: MessageDraftDatabase
    private lateinit var api: MessagingApi
    private lateinit var repository: MessagingRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            MessageDraftDatabase::class.java
        ).allowMainThreadQueries().build()
        api = mockk()
        repository = RemoteMessagingRepository(api, database.messageDraftDao())
    }

    @After
    fun tearDown() {
        database.close()
        RuntimeEnvironment.getApplication().deleteDatabase(DISK_DATABASE_NAME)
    }

    @Test
    fun sauvegardeEtRecuperation_conserventLeBrouillonDeLaConversation() = runTest {
        repository.saveDraft("conversation-1", "Message en cours")

        assertEquals("Message en cours", repository.draft("conversation-1"))
    }

    @Test
    fun sauvegardeExistante_metAJourLeBrouillon() = runTest {
        repository.saveDraft("conversation-1", "Ancien texte")
        repository.saveDraft("conversation-1", "Texte modifié")

        assertEquals("Texte modifié", repository.draft("conversation-1"))
    }

    @Test
    fun suppressionExplicite_etSuppressionInexistanteSontSansEffetDeBord() = runTest {
        repository.saveDraft("conversation-1", "À supprimer")
        repository.deleteDraft("conversation-1")
        repository.deleteDraft("conversation-inconnue")

        assertNull(repository.draft("conversation-1"))
        assertNull(repository.draft("conversation-inconnue"))
    }

    @Test
    fun brouillonsSontIsolesParConversation() = runTest {
        repository.saveDraft("conversation-1", "Texte A")
        repository.saveDraft("conversation-2", "Texte B")

        assertEquals("Texte A", repository.draft("conversation-1"))
        assertEquals("Texte B", repository.draft("conversation-2"))
    }

    @Test
    fun recreationDuRepository_restaureLeBrouillonDeLaBaseRoom() = runTest {
        repository.saveDraft("conversation-1", "Texte restauré")
        repository = RemoteMessagingRepository(api, database.messageDraftDao())

        assertEquals("Texte restauré", repository.draft("conversation-1"))
    }

    @Test
    fun contenuVideSupprimeLeBrouillonEtNestPasRestaure() = runTest {
        repository.saveDraft("conversation-1", "Texte existant")
        repository.saveDraft("conversation-1", "  \n  ")

        assertNull(repository.draft("conversation-1"))
    }

    @Test
    fun sauvegardeEtRestaurationNeDeclenchentAucunAppelReseau() = runTest {
        repository.saveDraft("conversation-1", "Brouillon local")
        repository.draft("conversation-1")

        coVerify(exactly = 0) { api.conversations() }
        coVerify(exactly = 0) { api.messages(any(), any(), any()) }
        coVerify(exactly = 0) { api.sendMessage(any(), any()) }
        coVerify(exactly = 0) { api.markRead(any()) }
    }

    @Test
    fun brouillonPersisteApresReouvertureDeLaBaseRoom() = runTest {
        val context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DISK_DATABASE_NAME)
        database.close()
        database = Room.databaseBuilder(
            context,
            MessageDraftDatabase::class.java,
            DISK_DATABASE_NAME
        ).allowMainThreadQueries().build()
        repository = RemoteMessagingRepository(api, database.messageDraftDao())

        repository.saveDraft("conversation-1", "Persisté sur disque")
        database.close()
        database = Room.databaseBuilder(
            context,
            MessageDraftDatabase::class.java,
            DISK_DATABASE_NAME
        ).allowMainThreadQueries().build()
        repository = RemoteMessagingRepository(api, database.messageDraftDao())

        assertEquals("Persisté sur disque", repository.draft("conversation-1"))
    }

    private companion object {
        const val DISK_DATABASE_NAME = "message-draft-persistence-test.db"
    }
}