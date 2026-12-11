package com.saviocsta.inklens.engine

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.saviocsta.inklens.model.ModelDownloadState
import com.saviocsta.inklens.model.SourceLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Gerencia os pacotes offline de tradução do ML Kit (Português + EN, KO, JA, ZH, ES).
 */
class ModelManager private constructor() {

    private val remoteModelManager = RemoteModelManager.getInstance()

    private val _states = MutableStateFlow<Map<String, ModelDownloadState>>(emptyMap())
    val states: StateFlow<Map<String, ModelDownloadState>> = _states.asStateFlow()

    val managedLanguageCodes: List<String> = listOf(TranslateLanguage.PORTUGUESE) +
        SourceLanguage.downloadableLanguages.mapNotNull { it.mlKitCode }

    suspend fun refreshStates() = withContext(Dispatchers.IO) {
        try {
            val downloaded = remoteModelManager
                .getDownloadedModels(TranslateRemoteModel::class.java)
                .await()
                .map { it.language }
                .toSet()

            _states.update { current ->
                buildMap {
                    for (code in managedLanguageCodes) {
                        val existing = current[code]
                        val nextState = when {
                            downloaded.contains(code) -> ModelDownloadState.DOWNLOADED
                            existing == ModelDownloadState.DOWNLOADING -> ModelDownloadState.DOWNLOADING
                            else -> ModelDownloadState.NOT_DOWNLOADED
                        }
                        put(code, nextState)
                    }
                }
            }
        } catch (_: Exception) {
            // Mantém estado anterior caso ocorra falha transitória
        }
    }

    suspend fun downloadLanguage(langCode: String, requireWifi: Boolean = false): Boolean {
        return withContext(Dispatchers.IO) {
            val codesToFetch = buildList {
                add(TranslateLanguage.PORTUGUESE)
                if (langCode != TranslateLanguage.PORTUGUESE) add(langCode)
            }

            _states.update { current ->
                current.toMutableMap().apply {
                    for (code in codesToFetch) {
                        if (this[code] != ModelDownloadState.DOWNLOADED) {
                            this[code] = ModelDownloadState.DOWNLOADING
                        }
                    }
                }
            }

            val conditions = DownloadConditions.Builder().apply {
                if (requireWifi) requireWifi()
            }.build()

            var allOk = true
            for (code in codesToFetch) {
                val model = TranslateRemoteModel.Builder(code).build()
                val alreadyDownloaded = runCatching {
                    remoteModelManager.isModelDownloaded(model).await()
                }.getOrDefault(false)

                if (alreadyDownloaded) {
                    setCodeState(code, ModelDownloadState.DOWNLOADED)
                    continue
                }

                val ok = runCatching {
                    remoteModelManager.download(model, conditions).await()
                    true
                }.getOrDefault(false)

                if (ok) {
                    setCodeState(code, ModelDownloadState.DOWNLOADED)
                } else {
                    setCodeState(code, ModelDownloadState.ERROR)
                    allOk = false
                }
            }
            allOk
        }
    }

    suspend fun downloadAllSupported(requireWifi: Boolean = false): Boolean = coroutineScope {
        // Garante Português primeiro
        val ptOk = downloadLanguage(TranslateLanguage.PORTUGUESE, requireWifi)
        val results = SourceLanguage.downloadableLanguages
            .mapNotNull { it.mlKitCode }
            .map { code -> async { downloadLanguage(code, requireWifi) } }
            .awaitAll()
        ptOk && results.all { it }
    }

    suspend fun deleteLanguage(langCode: String): Boolean = withContext(Dispatchers.IO) {
        val model = TranslateRemoteModel.Builder(langCode).build()
        val ok = runCatching {
            remoteModelManager.deleteDownloadedModel(model).await()
            true
        }.getOrDefault(false)
        if (ok) {
            setCodeState(langCode, ModelDownloadState.NOT_DOWNLOADED)
        }
        ok
    }

    suspend fun isPairReady(sourceCode: String): Boolean = withContext(Dispatchers.IO) {
        val ptModel = TranslateRemoteModel.Builder(TranslateLanguage.PORTUGUESE).build()
        val srcModel = TranslateRemoteModel.Builder(sourceCode).build()
        val ptReady = runCatching { remoteModelManager.isModelDownloaded(ptModel).await() }.getOrDefault(false)
        val srcReady = runCatching { remoteModelManager.isModelDownloaded(srcModel).await() }.getOrDefault(false)
        ptReady && srcReady
    }

    private fun setCodeState(code: String, state: ModelDownloadState) {
        _states.update { current ->
            current.toMutableMap().apply { put(code, state) }
        }
    }

    companion object {
        @Volatile
        private var instance: ModelManager? = null

        fun getInstance(): ModelManager {
            return instance ?: synchronized(this) {
                instance ?: ModelManager().also { instance = it }
            }
        }
    }
}
