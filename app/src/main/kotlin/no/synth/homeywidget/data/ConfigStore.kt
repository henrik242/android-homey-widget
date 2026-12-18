package no.synth.homeywidget.data

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import no.synth.homeywidget.model.AppConfig
import no.synth.homeywidget.model.Panel
import no.synth.homeywidget.model.Tile
import timber.log.Timber

val configJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

object AppConfigSerializer : Serializer<AppConfig> {
    override val defaultValue = AppConfig()

    override suspend fun readFrom(input: InputStream): AppConfig =
        decode(input.readBytes().decodeToString()) ?: throw CorruptionException("Cannot read config")

    /**
     * The config in [text]. A tile or panel that cannot be read (an action type from a newer
     * version, say) is dropped instead of losing everything. Null if nothing can be read.
     */
    internal fun decode(text: String): AppConfig? = try {
        configJson.decodeFromString(AppConfig.serializer(), text)
    } catch (e: SerializationException) {
        Timber.w(e, "Config has parts this version cannot read")
        decodeLeniently(text)
    } catch (e: IllegalArgumentException) {
        Timber.w(e, "Config has parts this version cannot read")
        decodeLeniently(text)
    }

    private fun decodeLeniently(text: String): AppConfig? = runCatching {
        val root = configJson.parseToJsonElement(text).jsonObject
        val panels = (root["panels"] as? JsonArray).orEmpty().mapNotNull { panel ->
            val obj = panel as? JsonObject ?: return@mapNotNull null
            val tiles = (obj["tiles"] as? JsonArray).orEmpty().filter { tile ->
                runCatching { configJson.decodeFromJsonElement(Tile.serializer(), tile) }.isSuccess
            }
            JsonObject(obj + ("tiles" to JsonArray(tiles)))
                .takeIf { runCatching { configJson.decodeFromJsonElement(Panel.serializer(), it) }.isSuccess }
        }
        configJson.decodeFromJsonElement(AppConfig.serializer(), JsonObject(root + ("panels" to JsonArray(panels))))
    }.onFailure { Timber.e(it, "Cannot read config") }.getOrNull()

    override suspend fun writeTo(t: AppConfig, output: OutputStream) {
        output.write(configJson.encodeToString(AppConfig.serializer(), t).encodeToByteArray())
    }
}

class ConfigStore(private val store: DataStore<AppConfig>) {
    val config: Flow<AppConfig> = store.data

    suspend fun current(): AppConfig = store.data.first()

    suspend fun update(transform: (AppConfig) -> AppConfig): AppConfig = store.updateData(transform)

    companion object {
        fun create(context: Context) = ConfigStore(
            DataStoreFactory.create(
                AppConfigSerializer,
                // Last resort, so that a broken file cannot keep the app from starting.
                corruptionHandler = ReplaceFileCorruptionHandler { AppConfig() },
            ) { context.dataStoreFile("config.json") }
        )
    }
}
