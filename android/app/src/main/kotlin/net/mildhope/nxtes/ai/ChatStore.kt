package net.mildhope.nxtes.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import net.mildhope.nxtes.sync.AiChat
import net.mildhope.nxtes.sync.AiChatInfo
import net.mildhope.nxtes.sync.SyncClient
import java.io.File

/** Where saved assistant chats live: the account when signed in, otherwise this device. */
interface ChatStore {
    suspend fun list(): List<AiChatInfo>
    suspend fun get(id: String): AiChat
    suspend fun save(id: String, title: String, data: JsonElement)
    suspend fun delete(id: String)
}

class ServerChats(private val client: SyncClient) : ChatStore {
    override suspend fun list() = client.aiChats()
    override suspend fun get(id: String) = client.aiChat(id)
    override suspend fun save(id: String, title: String, data: JsonElement) = client.saveAiChat(id, title, data)
    override suspend fun delete(id: String) = client.deleteAiChat(id)
}

/** One file per chat; a chat not used for [KEEP_DAYS] days is deleted, as on the server. */
class LocalChats(private val dir: File) : ChatStore {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun list(): List<AiChatInfo> = withContext(Dispatchers.IO) {
        val oldest = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
        dir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { file ->
            val chat = runCatching { json.decodeFromString<AiChat>(file.readText()) }.getOrNull()
            if (chat == null || chat.updatedAt < oldest) {
                file.delete()
                null
            } else {
                AiChatInfo(chat.id, chat.title, chat.updatedAt, file.length())
            }
        }.sortedByDescending { it.updatedAt }
    }

    override suspend fun get(id: String): AiChat = withContext(Dispatchers.IO) {
        json.decodeFromString(file(id).readText())
    }

    override suspend fun save(id: String, title: String, data: JsonElement) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val temp = File(dir, "$id.tmp")
        temp.writeText(json.encodeToString(AiChat(id, title, System.currentTimeMillis(), data)))
        check(temp.renameTo(file(id)) || (file(id).delete() && temp.renameTo(file(id))))
    }

    override suspend fun delete(id: String) {
        withContext(Dispatchers.IO) { file(id).delete() }
    }

    private fun file(id: String): File {
        require(id.all { it.isLetterOrDigit() || it == '-' }) { "bad chat id" }
        return File(dir, "$id.json")
    }

    companion object {
        const val KEEP_DAYS = 90
    }
}
