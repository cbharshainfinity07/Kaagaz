package com.kaagaz.app

import android.app.Application
import android.os.BatteryManager
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.kaagaz.app.actions.ActionPolicy
import com.kaagaz.app.actions.ScanActions
import com.kaagaz.app.actions.normalizeTrustedPhone
import com.kaagaz.app.actions.safeContactName
import com.kaagaz.app.ai.ActionType
import com.kaagaz.app.ai.FallbackReason
import com.kaagaz.app.ai.LlmOutcome
import com.kaagaz.app.ai.MeasuredLlm
import com.kaagaz.app.ai.MediaPipeLlm
import com.kaagaz.app.data.DocumentResult
import com.kaagaz.app.data.DocumentStore
import com.kaagaz.app.data.RuleBasedExtractor
import com.kaagaz.app.data.SavedDocument
import com.kaagaz.app.data.SavedDocumentRow
import com.kaagaz.app.data.TrustedContact
import com.kaagaz.app.ocr.DocumentOcr
import com.kaagaz.app.ocr.OcrResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

class ScanViewModel(
    application: Application,
    private val savedState: SavedStateHandle,
) : AndroidViewModel(application) {
    val photoName = savedState.getStateFlow<String?>(PHOTO_KEY, null)
    private val documentOcr = DocumentOcr()
    private val llm = MediaPipeLlm(application)
    private val store = DocumentStore(application)
    private val mutableOcrState = MutableStateFlow<OcrState>(OcrState.Idle)
    internal val ocrState = mutableOcrState.asStateFlow()
    private val mutableMetrics = MutableStateFlow<ScanMetrics?>(null)
    internal val metrics = mutableMetrics.asStateFlow()
    private var ocrJob: Job? = null
    private var pendingCapture: ScanStart? = null
    internal val savedDocuments = flow { emitAll(store.observeList()) }
        .map<List<SavedDocumentRow>, SavedListState>(SavedListState::Loaded)
        .catch { emit(SavedListState.Unavailable) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SavedListState.Loading)
    internal val trustedContact = flow { emitAll(store.observeContact()) }
        .map<TrustedContact?, ContactState>(ContactState::Loaded)
        .catch { emit(ContactState.Unavailable) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContactState.Loading)

    init {
        viewModelScope.launch {
            try {
                store.cleanInterruptedSaves()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Leave files in place when storage is temporarily unavailable.
            }
        }
        photoName.value?.let { name ->
            val now = SystemClock.elapsedRealtime()
            val started = savedState.get<Long>(SCAN_STARTED)?.takeIf { it in 0..now }
            val start = if (started == null) snapshot() else ScanStart(started, savedState[BATTERY_BEFORE])
            readPhoto(name, start, inHindi = savedState[SCAN_HINDI] ?: false)
        }
    }

    fun beginCapture() {
        pendingCapture = snapshot()
    }

    fun setPhoto(file: File, inHindi: Boolean) {
        val start = pendingCapture ?: snapshot()
        discardPhoto()
        savedState[PHOTO_KEY] = file.name
        savedState[SCAN_STARTED] = start.elapsedMillis
        savedState[BATTERY_BEFORE] = start.batteryPercent
        savedState[SCAN_HINDI] = inHindi
        readPhoto(file.name, start, inHindi)
    }

    fun discardPhoto() {
        ocrJob?.cancel()
        ocrJob = null
        pendingCapture = null
        mutableOcrState.value = OcrState.Idle
        photoName.value?.let { File(getApplication<Application>().cacheDir, it).delete() }
        savedState[PHOTO_KEY] = null
        savedState[SCAN_STARTED] = null
        savedState[BATTERY_BEFORE] = null
        savedState[SCAN_HINDI] = null
    }

    internal fun hasModel(): Boolean = llm.hasModel()

    internal fun releaseModelWhenIdle() {
        llm.releaseWhenIdle()
    }

    internal fun savedDocument(id: String) = flow { emitAll(store.observeDocument(id)) }
        .map<SavedDocument?, SavedDetailState> { document ->
            if (document == null) SavedDetailState.Unavailable else SavedDetailState.Loaded(document, store.savedPhoto(id))
        }
        .catch { emit(SavedDetailState.Unavailable) }

    internal fun confirmedScan(id: String, type: ActionType): ScanActions? {
        val scan = (ocrState.value as? OcrState.Ready)?.actions ?: return null
        return scan.takeIf {
            photoName.value == id && it.scanId == id &&
                ActionPolicy.options(it, LocalDate.now()).any { option -> option.type == type && option.block == null }
        }
    }

    internal suspend fun saveConfirmed(id: String, title: String, summary: String): Boolean {
        val scan = confirmedScan(id, ActionType.SAVE) ?: return false
        val result = (ocrState.value as? OcrState.Ready)?.result ?: return false
        return try {
            store.saveConfirmed(SavedDocument(id, title, summary, result.text, scan.document.risk.isRisky, System.currentTimeMillis()))
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    internal suspend fun rememberConfirmedContact(id: String, name: String, phone: String): TrustedContact? {
        if (confirmedScan(id, ActionType.FAMILY_ALERT) == null) return null
        return saveTrustedContact(name, phone)
    }

    internal suspend fun saveTrustedContact(name: String, phone: String): TrustedContact? {
        val contact = TrustedContact(
            name = safeContactName(name) ?: return null,
            phone = normalizeTrustedPhone(phone) ?: return null,
        )
        return try {
            store.rememberContact(contact)
            contact
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    internal suspend fun removeTrustedContact(): Boolean = try {
        store.forgetContact()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun readPhoto(name: String, start: ScanStart, inHindi: Boolean) {
        val file = File(getApplication<Application>().cacheDir, name)
        mutableOcrState.value = OcrState.Reading
        ocrJob = viewModelScope.launch {
            var ocrMillis: Long? = null
            var measured: MeasuredLlm? = null
            mutableOcrState.value = try {
                val result = documentOcr.read(file)
                ocrMillis = result.elapsedMillis
                val rules = withContext(Dispatchers.Default) {
                    result.text.takeIf(String::isNotBlank)?.let(RuleBasedExtractor::extract)
                }
                if (rules == null) {
                    OcrState.Ready(result, null, null)
                } else {
                    if (llm.hasModel()) mutableOcrState.value = OcrState.Analyzing
                    val llmStarted = SystemClock.elapsedRealtime()
                    val analysis = try {
                        llm.analyze(result.text, inHindi, rules)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        MeasuredLlm(
                            LlmOutcome.Fallback(FallbackReason.UNAVAILABLE),
                            SystemClock.elapsedRealtime() - llmStarted,
                            null,
                        )
                    }
                    measured = analysis
                    val outcome = analysis.outcome
                    val model = (outcome as? LlmOutcome.Success)?.plan
                    val document = model?.mergeWith(rules) ?: rules
                    val actions = ScanActions(name, document, rules, model?.suggestedActions.orEmpty().map { it.type })
                    OcrState.Ready(result, document, outcome, actions)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                OcrState.Failed
            }
            val outcome = measured?.outcome
            mutableMetrics.value = ScanMetrics(
                ocrMillis = ocrMillis,
                llmMillis = measured?.elapsedMillis,
                totalMillis = (SystemClock.elapsedRealtime() - start.elapsedMillis).coerceAtLeast(0L),
                outputTokens = if (measured == null) 0 else measured.outputTokens,
                path = when (outcome) {
                    is LlmOutcome.Success -> ScanPath.MODEL
                    is LlmOutcome.Fallback -> ScanPath.RULES
                    null -> ScanPath.NO_RESULT
                },
                fallbackReason = (outcome as? LlmOutcome.Fallback)?.reason,
                batteryBefore = start.batteryPercent,
                batteryAfter = readBattery(),
            )
        }
    }

    private fun snapshot() = ScanStart(SystemClock.elapsedRealtime(), readBattery())

    private fun readBattery(): Int? = try {
        getApplication<Application>().getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.let(::batteryPercentage)
    } catch (_: RuntimeException) {
        null
    }

    override fun onCleared() {
        discardPhoto()
        llm.dispose()
    }

    private companion object {
        const val PHOTO_KEY = "photo_name"
        const val SCAN_STARTED = "scan_started"
        const val BATTERY_BEFORE = "battery_before"
        const val SCAN_HINDI = "scan_hindi"
    }
}

internal sealed interface ContactState {
    data object Loading : ContactState
    data object Unavailable : ContactState
    data class Loaded(val contact: TrustedContact?) : ContactState
}

internal sealed interface OcrState {
    data object Idle : OcrState
    data object Reading : OcrState
    data object Analyzing : OcrState
    data object Failed : OcrState
    data class Ready(
        val result: OcrResult,
        val document: DocumentResult?,
        val analysis: LlmOutcome?,
        val actions: ScanActions? = null,
    ) : OcrState
}

internal sealed interface SavedListState {
    data object Loading : SavedListState
    data object Unavailable : SavedListState
    data class Loaded(val items: List<SavedDocumentRow>) : SavedListState
}

internal sealed interface SavedDetailState {
    data object Loading : SavedDetailState
    data object Unavailable : SavedDetailState
    data class Loaded(val document: SavedDocument, val photo: File?) : SavedDetailState
}
