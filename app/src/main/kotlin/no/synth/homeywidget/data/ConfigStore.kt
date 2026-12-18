package no.synth.homeywidget.data

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.dataStoreFile
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import no.synth.homeywidget.model.AppConfig

val configJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

object AppConfigSerializer : Serializer<AppConfig> {
    override val defaultValue = AppConfig()

    override suspend fun readFrom(input: InputStream): AppConfig = try {
        configJson.decodeFromString(AppConfig.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("Cannot read config", e)
    }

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
            DataStoreFactory.create(AppConfigSerializer) { context.dataStoreFile("config.json") }
        )
    }
}
