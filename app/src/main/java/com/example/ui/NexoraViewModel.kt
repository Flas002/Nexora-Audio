package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.audio.SyncPreviewPlayer
import com.example.core.ffmpeg.CodecCapabilityRegistry
import com.example.core.ffmpeg.FfmpegNativeBridge
import com.example.core.model.AnalysisPreset
import com.example.core.model.AnalysisProgress
import com.example.core.model.AnalysisStage
import com.example.core.model.AudioExportFormat
import com.example.core.model.AudioTrackInfo
import com.example.core.model.CodecSupportInfo
import com.example.core.model.ContainerSupportInfo
import com.example.core.model.ExportMode
import com.example.core.model.ExportProgress
import com.example.core.model.MediaFileInfo
import com.example.core.model.PreviewMixMode
import com.example.core.model.ReferenceMode
import com.example.core.model.SyncAnalysisResult
import com.example.core.service.SyncProcessingService
import com.example.data.repository.UserPreferences
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val referenceMode: ReferenceMode = ReferenceMode.VIDEO,
    val referenceMedia: MediaFileInfo? = null,
    val selectedReferenceTrack: AudioTrackInfo? = null,
    val targetMedia: MediaFileInfo? = null,
    val selectedTargetTrack: AudioTrackInfo? = null,
    val isInspectingRef: Boolean = false,
    val isInspectingTarget: Boolean = false,
    val inspectionError: String? = null,
    val analysisProgress: AnalysisProgress = AnalysisProgress(),
    val activeAnalysisError: String? = null,
    val currentResult: SyncAnalysisResult? = null,
    val fineTuneDelayMs: Long = 0L,
    val isPreviewPlaying: Boolean = false,
    val previewMixMode: PreviewMixMode = PreviewMixMode.BOTH_MIX,
    val previewAfterMode: Boolean = true,
    val previewAvailable: Boolean = false,
    val exportMode: ExportMode = ExportMode.CORRECTED_AUDIO,
    val audioExportFormat: AudioExportFormat = AudioExportFormat.WAV_PCM16,
    val includeOriginalAudioInMux: Boolean = true,
    val outputLanguageCode: String = "hin",
    val exportProgress: ExportProgress = ExportProgress(),
    val cacheSizeBytes: Long = 0L,
    val availableStorageBytes: Long = -1L,
    val codecCapabilities: List<CodecSupportInfo> = emptyList(),
    val containerCapabilities: List<ContainerSupportInfo> = emptyList(),
    val engineSummary: String = FfmpegNativeBridge.engineSummary,
    val statusBannerMessage: String? = null,
) {
    val analyzeDisabledReason: String?
        get() = when {
            isInspectingRef || isInspectingTarget -> "Inspecting selected media file…"
            referenceMedia == null -> "Select a reference video or audio file to continue."
            selectedReferenceTrack == null -> "No reference audio track selected inside '${referenceMedia.displayName}'."
            !selectedReferenceTrack.isSupportedByDevice ->
                "Reference track ${selectedReferenceTrack.codecName} (${selectedReferenceTrack.mimeType}) has no decoder on this device or in the bundled FFmpeg build. Choose another track."
            targetMedia == null -> "Select a target dubbed audio file to continue."
            selectedTargetTrack == null -> "No audio track detected inside '${targetMedia.displayName}'."
            !selectedTargetTrack.isSupportedByDevice ->
                "Target codec ${selectedTargetTrack.codecName} (${selectedTargetTrack.mimeType}) has no decoder on this device or in the bundled FFmpeg build. Convert to WAV/AAC/FLAC to continue."
            else -> null
        }

    val canStartAnalysis: Boolean
        get() = analyzeDisabledReason == null

    val hasUnsupportedSelection: Boolean
        get() = (selectedReferenceTrack != null && !selectedReferenceTrack.isSupportedByDevice) ||
            (selectedTargetTrack != null && !selectedTargetTrack.isSupportedByDevice)
}

internal fun pickDefaultReferenceTrack(tracks: List<AudioTrackInfo>): AudioTrackInfo? {
    val supported = tracks.filter { it.isSupportedByDevice }
    if (supported.isNotEmpty()) {
        return supported.firstOrNull {
            it.language.equals("eng", ignoreCase = true) || it.language.equals("en", ignoreCase = true)
        } ?: supported.first()
    }
    return tracks.firstOrNull()
}

internal fun pickDefaultTargetTrack(tracks: List<AudioTrackInfo>): AudioTrackInfo? {
    return tracks.firstOrNull { it.isSupportedByDevice } ?: tracks.firstOrNull()
}

class NexoraViewModel(
    private val app: Application,
    private val container: AppContainer,
) : AndroidViewModel(app) {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val history: StateFlow<List<SyncAnalysisResult>> = container.historyRepository.allResults
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var analysisJob: Job? = null
    private var exportJob: Job? = null
    private var previewJob: Job? = null
    private val previewPlayer = SyncPreviewPlayer()

    private var previewRefPcm: FloatArray = FloatArray(0)
    private var previewTargetPcm: FloatArray = FloatArray(0)
    private var previewSampleRate: Int = 8000

    init {
        refreshDiagnostics()
    }

    fun setReferenceMode(mode: ReferenceMode) {
        _uiState.update {
            if (it.referenceMode == mode) it
            else it.copy(
                referenceMode = mode,
                referenceMedia = null,
                selectedReferenceTrack = null,
                inspectionError = null,
                exportMode = if (mode == ReferenceMode.VIDEO) ExportMode.MUX_INTO_VIDEO else ExportMode.CORRECTED_AUDIO,
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(inspectionError = null, activeAnalysisError = null, statusBannerMessage = null) }
    }

    fun onReferenceFilePicked(uri: Uri) {
        takePersistableReadPermission(uri)
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingRef = true, inspectionError = null) }
            try {
                val info = withContext(Dispatchers.IO) {
                    container.mediaEngine.inspectMedia(uri)
                }
                val defaultTrack = pickDefaultReferenceTrack(info.audioTracks)
                _uiState.update {
                    it.copy(
                        referenceMedia = info,
                        selectedReferenceTrack = defaultTrack,
                        isInspectingRef = false,
                        inspectionError = if (info.audioTracks.isEmpty()) {
                            "No audio tracks were detected inside '${info.displayName}'."
                        } else null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInspectingRef = false,
                        inspectionError = e.message ?: "Failed to read reference media file.",
                    )
                }
            }
        }
    }

    fun onTargetFilePicked(uri: Uri) {
        takePersistableReadPermission(uri)
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingTarget = true, inspectionError = null) }
            try {
                val info = withContext(Dispatchers.IO) {
                    container.mediaEngine.inspectMedia(uri)
                }
                val defaultTrack = pickDefaultTargetTrack(info.audioTracks)
                _uiState.update {
                    it.copy(
                        targetMedia = info,
                        selectedTargetTrack = defaultTrack,
                        isInspectingTarget = false,
                        inspectionError = if (info.audioTracks.isEmpty()) {
                            "No audio tracks found in '${info.displayName}'."
                        } else null,
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInspectingTarget = false,
                        inspectionError = e.message ?: "Failed to read target audio file.",
                    )
                }
            }
        }
    }

    fun selectReferenceTrack(track: AudioTrackInfo) {
        _uiState.update { it.copy(selectedReferenceTrack = track) }
    }

    fun selectTargetTrack(track: AudioTrackInfo) {
        _uiState.update { it.copy(selectedTargetTrack = track) }
    }

    fun startAnalysis(onCompleted: () -> Unit) {
        val state = _uiState.value
        val refMedia = state.referenceMedia ?: return
        val refTrack = state.selectedReferenceTrack ?: return
        val tgtMedia = state.targetMedia ?: return
        val tgtTrack = state.selectedTargetTrack ?: return
        val prefs = preferences.value

        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeAnalysisError = null,
                    analysisProgress = AnalysisProgress(
                        stage = AnalysisStage.VALIDATING,
                        fraction = 0.02f,
                        detailMessage = "Preparing offline analysis pipeline…",
                        totalSegments = prefs.analysisPreset.segmentCount,
                    ),
                )
            }

            SyncProcessingService.startOrUpdate(
                context = app,
                title = "NEXORA AUDIO SYNC",
                detail = "Analyzing ${tgtMedia.displayName}…",
                percent = 5,
                isUpdate = false,
            )

            try {
                val output = container.syncEngine.analyze(
                    referenceMode = state.referenceMode,
                    referenceInfo = refMedia,
                    referenceTrack = refTrack,
                    targetInfo = tgtMedia,
                    targetTrack = tgtTrack,
                    preset = prefs.analysisPreset,
                    maxSearchWindowSec = prefs.maxSearchWindowSec,
                    onProgress = { progress ->
                        _uiState.update { it.copy(analysisProgress = progress) }
                        SyncProcessingService.startOrUpdate(
                            context = app,
                            title = "NEXORA AUDIO SYNC • ${(progress.fraction * 100).toInt()}%",
                            detail = progress.detailMessage,
                            percent = (progress.fraction * 100).toInt(),
                            isUpdate = true,
                        )
                    },
                )

                _uiState.update {
                    it.copy(
                        analysisProgress = it.analysisProgress.copy(
                            stage = AnalysisStage.SAVING,
                            fraction = 0.98f,
                            detailMessage = "Saving analysis to offline Room database…",
                        ),
                    )
                }

                val savedId = container.historyRepository.saveResult(output.result)
                val finalResult = output.result.copy(id = savedId)

                previewRefPcm = output.previewRefSamples
                previewTargetPcm = output.previewTargetSamples
                previewSampleRate = output.previewSampleRateHz

                _uiState.update {
                    it.copy(
                        currentResult = finalResult,
                        fineTuneDelayMs = finalResult.recommendedDelayMs,
                        previewAvailable = previewRefPcm.isNotEmpty() && previewTargetPcm.isNotEmpty(),
                        previewAfterMode = true,
                        exportMode = if (finalResult.referenceMode == ReferenceMode.VIDEO) {
                            ExportMode.MUX_INTO_VIDEO
                        } else {
                            ExportMode.CORRECTED_AUDIO
                        },
                        exportProgress = ExportProgress(),
                        outputLanguageCode = prefs.defaultDubLanguage,
                        analysisProgress = it.analysisProgress.copy(
                            stage = AnalysisStage.COMPLETED,
                            fraction = 1f,
                            detailMessage = "Sync analysis finished.",
                        ),
                    )
                }
                refreshDiagnostics()
                onCompleted()
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        analysisProgress = it.analysisProgress.copy(
                            stage = AnalysisStage.CANCELLED,
                            detailMessage = "Analysis cancelled. Temporary buffers cleaned.",
                        ),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        activeAnalysisError = e.message ?: "Unexpected error during offline analysis.",
                        analysisProgress = it.analysisProgress.copy(
                            stage = AnalysisStage.ERROR,
                            detailMessage = e.message ?: "Analysis failed.",
                        ),
                    )
                }
            } finally {
                SyncProcessingService.stop(app)
            }
        }
    }

    fun cancelAnalysis() {
        analysisJob?.cancel()
        analysisJob = null
        SyncProcessingService.stop(app)
    }

    fun openHistoryResult(result: SyncAnalysisResult) {
        stopPreview()
        previewRefPcm = FloatArray(0)
        previewTargetPcm = FloatArray(0)
        _uiState.update {
            it.copy(
                currentResult = result,
                fineTuneDelayMs = result.userFineTuneDelayMs,
                previewAvailable = false,
                exportProgress = ExportProgress(),
                exportMode = if (result.referenceMode == ReferenceMode.VIDEO) {
                    ExportMode.MUX_INTO_VIDEO
                } else {
                    ExportMode.CORRECTED_AUDIO
                },
            )
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            container.historyRepository.deleteById(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            container.historyRepository.clearAll()
            _uiState.update { it.copy(statusBannerMessage = "Analysis history cleared.") }
        }
    }

    fun setFineTuneDelay(delayMs: Long) {
        val clamped = delayMs.coerceIn(-60_000L, 60_000L)
        _uiState.update { it.copy(fineTuneDelayMs = clamped) }
        val activeId = _uiState.value.currentResult?.id ?: 0L
        if (activeId > 0L) {
            viewModelScope.launch {
                container.historyRepository.updateFineTuneDelay(activeId, clamped)
            }
        }
    }

    fun nudgeFineTuneDelay(deltaMs: Long) {
        setFineTuneDelay(_uiState.value.fineTuneDelayMs + deltaMs)
    }

    fun resetFineTuneDelay() {
        val recommended = _uiState.value.currentResult?.recommendedDelayMs ?: 0L
        setFineTuneDelay(recommended)
    }

    fun setPreviewMixMode(mode: PreviewMixMode) {
        _uiState.update { it.copy(previewMixMode = mode) }
    }

    fun setPreviewAfterMode(after: Boolean) {
        _uiState.update { it.copy(previewAfterMode = after) }
    }

    fun togglePreviewPlayback() {
        if (_uiState.value.isPreviewPlaying) {
            stopPreview()
            return
        }
        val state = _uiState.value
        val activeDelay = if (state.previewAfterMode) state.fineTuneDelayMs else 0L

        // If opened from history without cached preview PCM, decode a quick 8s snippet first
        if (previewRefPcm.isEmpty() || previewTargetPcm.isEmpty()) {
            val result = state.currentResult ?: return
            previewJob?.cancel()
            previewJob = viewModelScope.launch {
                _uiState.update { it.copy(isPreviewPlaying = true, statusBannerMessage = "Loading preview clip…") }
                try {
                    val midMs = (minOf(result.referenceDurationMs, result.targetDurationMs) / 2L).coerceAtLeast(0L)
                    val refWin = container.mediaEngine.decodeWindowMono(
                        uri = Uri.parse(result.referenceUri),
                        displayName = result.referenceName,
                        trackIndex = result.referenceTrackIndex,
                        startMs = midMs,
                        durationMs = 8_000L,
                    )
                    val tgtWin = container.mediaEngine.decodeWindowMono(
                        uri = Uri.parse(result.targetUri),
                        displayName = result.targetName,
                        trackIndex = 0,
                        startMs = midMs,
                        durationMs = 8_000L,
                    )
                    previewRefPcm = refWin.monoSamples
                    previewTargetPcm = tgtWin.monoSamples
                    previewSampleRate = refWin.sampleRateHz
                    _uiState.update { it.copy(previewAvailable = true, statusBannerMessage = null) }
                    previewPlayer.playPreview(
                        refMono = previewRefPcm,
                        tgtMono = previewTargetPcm,
                        sampleRateHz = previewSampleRate,
                        delayMs = activeDelay,
                        mixMode = state.previewMixMode,
                        onFinished = { _uiState.update { s -> s.copy(isPreviewPlaying = false) } },
                    )
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            isPreviewPlaying = false,
                            statusBannerMessage = "Preview unavailable: ${e.message}",
                        )
                    }
                }
            }
            return
        }

        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            _uiState.update { it.copy(isPreviewPlaying = true) }
            previewPlayer.playPreview(
                refMono = previewRefPcm,
                tgtMono = previewTargetPcm,
                sampleRateHz = previewSampleRate,
                delayMs = activeDelay,
                mixMode = state.previewMixMode,
                onFinished = { _uiState.update { s -> s.copy(isPreviewPlaying = false) } },
            )
        }
    }

    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        previewPlayer.stop()
        _uiState.update { it.copy(isPreviewPlaying = false) }
    }

    fun setExportMode(mode: ExportMode) {
        _uiState.update { it.copy(exportMode = mode, exportProgress = ExportProgress()) }
    }

    fun setAudioExportFormat(format: AudioExportFormat) {
        _uiState.update { it.copy(audioExportFormat = format) }
    }

    fun setIncludeOriginalAudioInMux(include: Boolean) {
        _uiState.update { it.copy(includeOriginalAudioInMux = include) }
    }

    fun setOutputLanguageCode(code: String) {
        _uiState.update { it.copy(outputLanguageCode = code) }
        viewModelScope.launch {
            container.preferencesRepository.setDefaultDubLanguage(code)
        }
    }

    fun suggestedExportFileName(): String {
        val state = _uiState.value
        val result = state.currentResult
        val base = (result?.targetName ?: state.targetMedia?.displayName ?: "synced_audio")
            .substringBeforeLast('.')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .take(40)
        val sign = if (state.fineTuneDelayMs >= 0) "plus" else "minus"
        val ms = kotlin.math.abs(state.fineTuneDelayMs)
        return when (state.exportMode) {
            ExportMode.CORRECTED_AUDIO -> "${base}_synced_${sign}${ms}ms.${state.audioExportFormat.extension}"
            ExportMode.MUX_INTO_VIDEO -> {
                val vidBase = (result?.referenceName ?: state.referenceMedia?.displayName ?: "video")
                    .substringBeforeLast('.')
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .take(32)
                "${vidBase}_${state.outputLanguageCode.lowercase()}_synced.mp4"
            }
        }
    }

    fun startExport(outputUri: Uri) {
        val state = _uiState.value
        val result = state.currentResult ?: return
        val delayMs = state.fineTuneDelayMs
        val targetUri = Uri.parse(result.targetUri)
        val refUri = Uri.parse(result.referenceUri)
        val fileName = suggestedExportFileName()

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    exportProgress = ExportProgress(
                        isRunning = true,
                        fraction = 0.02f,
                        stageMessage = "Checking available storage space…",
                    ),
                )
            }

            if (!container.mediaEngine.hasEnoughStorage(32L * 1024L * 1024L)) {
                _uiState.update {
                    it.copy(
                        exportProgress = ExportProgress(
                            isRunning = false,
                            errorMessage = "Insufficient free storage for temporary export buffer.",
                        ),
                    )
                }
                return@launch
            }

            SyncProcessingService.startOrUpdate(
                context = app,
                title = "NEXORA EXPORT",
                detail = "Preparing $fileName…",
                percent = 5,
                isUpdate = false,
            )

            try {
                when (state.exportMode) {
                    ExportMode.CORRECTED_AUDIO -> {
                        val sizeBytes = withContext(Dispatchers.IO) {
                            container.mediaEngine.exportCorrectedAudio(
                                targetUri = targetUri,
                                targetDisplayName = result.targetName,
                                targetTrackIndex = state.selectedTargetTrack?.trackIndex ?: 0,
                                delayMs = delayMs,
                                format = state.audioExportFormat,
                                outputUri = outputUri,
                                targetAudioStreamOrdinal = state.selectedTargetTrack?.audioStreamOrdinal ?: 0,
                                onStage = { msg, frac ->
                                    _uiState.update {
                                        it.copy(
                                            exportProgress = ExportProgress(
                                                isRunning = true,
                                                fraction = frac,
                                                stageMessage = msg,
                                            ),
                                        )
                                    }
                                    SyncProcessingService.startOrUpdate(
                                        context = app,
                                        title = "NEXORA EXPORT • ${(frac * 100).toInt()}%",
                                        detail = msg,
                                        percent = (frac * 100).toInt(),
                                        isUpdate = true,
                                    )
                                },
                            )
                        }
                        _uiState.update {
                            it.copy(
                                exportProgress = ExportProgress(
                                    isRunning = false,
                                    fraction = 1f,
                                    stageMessage = "Corrected audio exported successfully.",
                                    isComplete = true,
                                    outputUriString = outputUri.toString(),
                                    outputFileName = fileName,
                                    outputSizeBytes = sizeBytes,
                                ),
                            )
                        }
                    }

                    ExportMode.MUX_INTO_VIDEO -> {
                        val (sizeBytes, warning) = withContext(Dispatchers.IO) {
                            container.mediaEngine.muxCorrectedAudioIntoVideo(
                                refVideoUri = refUri,
                                refAudioTrackIndex = result.referenceTrackIndex,
                                includeOriginalAudio = state.includeOriginalAudioInMux,
                                targetAudioUri = targetUri,
                                targetDisplayName = result.targetName,
                                targetTrackIndex = state.selectedTargetTrack?.trackIndex ?: 0,
                                delayMs = delayMs,
                                outputLanguageCode = state.outputLanguageCode,
                                outputUri = outputUri,
                                targetAudioStreamOrdinal = state.selectedTargetTrack?.audioStreamOrdinal ?: 0,
                                onStage = { msg, frac ->
                                    _uiState.update {
                                        it.copy(
                                            exportProgress = ExportProgress(
                                                isRunning = true,
                                                fraction = frac,
                                                stageMessage = msg,
                                            ),
                                        )
                                    }
                                    SyncProcessingService.startOrUpdate(
                                        context = app,
                                        title = "NEXORA MUX • ${(frac * 100).toInt()}%",
                                        detail = msg,
                                        percent = (frac * 100).toInt(),
                                        isUpdate = true,
                                    )
                                },
                            )
                        }
                        _uiState.update {
                            it.copy(
                                exportProgress = ExportProgress(
                                    isRunning = false,
                                    fraction = 1f,
                                    stageMessage = "Video muxed without re-encoding video stream.",
                                    isComplete = true,
                                    outputUriString = outputUri.toString(),
                                    outputFileName = fileName,
                                    outputSizeBytes = sizeBytes,
                                    warningMessage = warning,
                                ),
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        exportProgress = ExportProgress(
                            isRunning = false,
                            errorMessage = "Export cancelled. Temporary files removed.",
                        ),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        exportProgress = ExportProgress(
                            isRunning = false,
                            errorMessage = e.message ?: "Export failed.",
                        ),
                    )
                }
            } finally {
                SyncProcessingService.stop(app)
                refreshDiagnostics()
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        SyncProcessingService.stop(app)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.preferencesRepository.setThemeMode(mode) }
    }

    fun setAnalysisPreset(preset: AnalysisPreset) {
        viewModelScope.launch { container.preferencesRepository.setAnalysisPreset(preset) }
    }

    fun setMaxSearchWindowSec(seconds: Int) {
        viewModelScope.launch { container.preferencesRepository.setMaxSearchWindowSec(seconds) }
    }

    fun clearTempCache() {
        viewModelScope.launch(Dispatchers.IO) {
            container.mediaEngine.clearTempCache()
            refreshDiagnostics()
            _uiState.update { it.copy(statusBannerMessage = "Temporary audio cache cleared.") }
        }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch(Dispatchers.IO) {
            val cache = container.mediaEngine.getCacheSizeBytes()
            val free = container.mediaEngine.getAvailableStorageBytes()
            val codecs = CodecCapabilityRegistry.inspectAudioCodecs()
            val containers = CodecCapabilityRegistry.inspectContainers()
            _uiState.update {
                it.copy(
                    cacheSizeBytes = cache,
                    availableStorageBytes = free,
                    codecCapabilities = codecs,
                    containerCapabilities = containers,
                )
            }
        }
    }

    private fun takePersistableReadPermission(uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopPreview()
        analysisJob?.cancel()
        exportJob?.cancel()
    }

    class Factory(
        private val application: Application,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NexoraViewModel(application, container) as T
        }
    }
}
