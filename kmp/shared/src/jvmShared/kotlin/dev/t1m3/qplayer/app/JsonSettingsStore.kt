package dev.t1m3.qplayer.app

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import dev.t1m3.qplayer.settings.SettingsStore
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.StorageFiles
import dev.t1m3.qplayer.util.Logger
import java.nio.file.Files
import java.nio.file.Path

/**
 * [SettingsStore] as a JSON object at `<AppDirs base>/config/settings.json`, the
 * file earlier desktop releases wrote, so existing settings carry over. Every write
 * replaces the file atomically.
 */
class JsonSettingsStore(private val file: Path = AppDirs.configFile("settings.json")) : SettingsStore {

    private var values: JsonObject = read(file)

    @Synchronized
    override fun getBool(key: String, def: Boolean): Boolean =
        runCatching { values.get(key)?.asBoolean }.getOrNull() ?: def

    @Synchronized
    override fun getInt(key: String, def: Int): Int =
        runCatching { values.get(key)?.asInt }.getOrNull() ?: def

    @Synchronized
    override fun getString(key: String, def: String?): String? =
        runCatching { values.get(key)?.asString }.getOrNull() ?: def

    @Synchronized
    override fun has(key: String): Boolean = values.has(key)

    @Synchronized
    override fun putBool(key: String, value: Boolean) {
        values.addProperty(key, value)
        persist()
    }

    @Synchronized
    override fun putInt(key: String, value: Int) {
        values.addProperty(key, value)
        persist()
    }

    @Synchronized
    override fun putString(key: String, value: String?) {
        values.addProperty(key, value)
        persist()
    }

    @Synchronized
    override fun putBatch(values: Map<String, Any>) {
        val next = JsonObject()
        for ((key, value) in this.values.entrySet()) next.add(key, value)
        for ((key, value) in values) when (value) {
            is Boolean -> next.addProperty(key, value)
            is Int -> next.addProperty(key, value)
            is String -> next.addProperty(key, value)
            else -> error("Unsupported settings value")
        }
        StorageFiles.writeUtf8Atomic(file, GSON.toJson(next))
        this.values = next
    }

    // Called with this instance's monitor held through serialization and replacement.
    private fun persist() {
        try {
            StorageFiles.writeUtf8Atomic(file, GSON.toJson(values))
        } catch (e: Exception) {
            Logger.warn("settings write failed: {}", e)
        }
    }

    private companion object {
        val GSON = GsonBuilder().setPrettyPrinting().create()

        fun read(file: Path): JsonObject {
            try {
                if (Files.isRegularFile(file)) {
                    GSON.fromJson(StorageFiles.readUtf8(file), JsonObject::class.java)?.let { return it }
                }
            } catch (e: Exception) {
                Logger.warn("settings read failed: {}", e)
            }
            return JsonObject()
        }
    }
}
