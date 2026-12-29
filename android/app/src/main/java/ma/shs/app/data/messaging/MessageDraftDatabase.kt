package ma.shs.app.data.messaging

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Entity(tableName = "message_drafts")
data class MessageDraftEntity(
    @PrimaryKey val conversationId: String,
    val content: String
)

@Dao
interface MessageDraftDao {
    @Query("SELECT * FROM message_drafts WHERE conversationId = :conversationId LIMIT 1")
    suspend fun findByConversationId(conversationId: String): MessageDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: MessageDraftEntity)

    @Query("DELETE FROM message_drafts WHERE conversationId = :conversationId")
    suspend fun delete(conversationId: String)
}

@Database(entities = [MessageDraftEntity::class], version = 1, exportSchema = false)
abstract class MessageDraftDatabase : RoomDatabase() {
    abstract fun messageDraftDao(): MessageDraftDao
}

@Module
@InstallIn(SingletonComponent::class)
object MessageDraftDatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): MessageDraftDatabase =
        Room.databaseBuilder(context, MessageDraftDatabase::class.java, "message-drafts.db").build()

    @Provides
    @Singleton
    fun messageDraftDao(database: MessageDraftDatabase): MessageDraftDao = database.messageDraftDao()
}