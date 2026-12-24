package com.jueling.audio.bridge

import android.content.Context
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.jueling_core.AppSnapshot
import uniffi.jueling_core.ConnectionStatus
import uniffi.jueling_core.CoreCallback
import uniffi.jueling_core.DsdOutputMode
import uniffi.jueling_core.JuelingCore
import uniffi.jueling_core.NasProfile
import uniffi.jueling_core.PlayMode
import uniffi.jueling_core.PlayQueueState
import uniffi.jueling_core.PlayerState
import uniffi.jueling_core.BrowserState
import uniffi.jueling_core.HardwareSettings
import uniffi.jueling_core.QueueTrack

/**
 * Process-wide bridge holding the Rust JuelingCore singleton and exposing reactive StateFlows.
 */
object CoreRepository {
    private var core: JuelingCore? = null

    private val _snapshot = MutableStateFlow(
        AppSnapshot(
            connection = ConnectionStatus.Disconnected,
            devices = emptyList(),
            player = PlayerState(
                isPlaying = false,
                isMuted = false,
                volume = 0u,
                positionSec = 0u,
                durationSec = 0u,
                playMode = PlayMode.LIST_LOOP,
                trackTitle = "",
                dirName = "",
                sourceLabel = "",
                audioSpec = uniffi.jueling_core.AudioSpec("", 0u, 0u),
                disk = 0,
                idx = 0,
                coverFilePath = null,
                isCurrentFav = false
            ),
            settings = HardwareSettings(
                deviceModel = "",
                coreVersion = "",
                audioVersion = "",
                dsdOutput = DsdOutputMode.NATIVE,
                dsdChannelSwap = false,
                gaplessPlay = true,
                pcmFilterIndex = 0u,
                dsdFilterIndex = 0u,
                backlightOn = true,
                autoLyrics = true
            ),
            browser = BrowserState(
                currentSourceName = "",
                currentDisk = 0,
                currentDirIdx = 0,
                currentPathLabel = "",
                isSearchMode = false,
                isLoading = false,
                sources = emptyList(),
                items = emptyList()
            ),
            playlists = emptyList(),
            queue = PlayQueueState(
                queueSourceName = "",
                isFromPlaylist = false,
                playMode = PlayMode.LIST_LOOP,
                currentIndex = 0u,
                tracks = emptyList()
            ),
            invalidTrackKeys = emptyList()
        )
    )
    val snapshot: StateFlow<AppSnapshot> = _snapshot.asStateFlow()

    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    private val _nasShares = MutableSharedFlow<Pair<String, List<String>>>(extraBufferCapacity = 8)
    val nasShares: SharedFlow<Pair<String, List<String>>> = _nasShares.asSharedFlow()

    private val _pendingNasTargets = MutableStateFlow<List<String>>(emptyList())
    val pendingNasTargets: StateFlow<List<String>> = _pendingNasTargets.asStateFlow()

    fun init(context: Context) {
        if (core != null) return
        val dataDir = context.filesDir.absolutePath
        val cacheDir = context.cacheDir.absolutePath
        core = JuelingCore(
            dataDir = dataDir,
            cacheDir = cacheDir,
            callback = object : CoreCallback {
                override fun onSnapshot(snapshot: AppSnapshot) {
                    _snapshot.value = snapshot
                    val pending = _pendingNasTargets.value
                    if (pending.isNotEmpty() && snapshot.browser.currentDisk < 0) {
                        val remaining = pending.filter { target ->
                            snapshot.browser.items.none { item ->
                                item.title.equals(target, ignoreCase = true)
                            }
                        }
                        if (remaining.size != pending.size) {
                            _pendingNasTargets.value = remaining
                        }
                    }
                }

                override fun onToast(message: String) {
                    _toasts.tryEmit(message)
                }

                override fun onNasSharesFound(ip: String, shares: List<String>) {
                    _nasShares.tryEmit(ip to shares)
                }
            }
        )
    }

    fun requireCore(): JuelingCore =
        requireNotNull(core) { "CoreRepository.init(context) must be called first." }

    fun connectDevice(ip: String) = core?.connectDevice(ip)
    fun refreshSources() = core?.refreshSources()
    fun rebuildTrackIndex() = core?.rebuildTrackIndex()
    fun deleteSource(disk: Int) = core?.deleteSource(disk)
    fun rescanSource(disk: Int, itemType: String) = core?.rescanSource(disk, itemType)
    fun openDir(disk: Int, idx: Int) = core?.openDir(disk, idx)
    fun goParentOrRefresh() = core?.goParentOrRefresh()
    fun search(keyword: String) = core?.search(keyword)
    fun scanNasShares(ip: String, user: String, pass: String) = core?.scanNasShares(ip, user, pass)
    fun mountNasShares(ip: String, user: String, pass: String, shares: List<String>) {
        _pendingNasTargets.value = shares.map { "//${ip.trim()}/$it" }
        core?.mountNasShares(ip, user, pass, shares)
    }
    fun clearPendingNasTargets() {
        _pendingNasTargets.value = emptyList()
    }
    fun loadLatestNasProfile(): NasProfile? = core?.loadLatestNasProfile()

    fun createPlaylist(name: String): Long? = core?.createPlaylist(name)
    fun deletePlaylist(id: Long) = core?.deletePlaylist(id)
    fun getPlaylistTracks(id: Long): List<QueueTrack> = core?.getPlaylistTracks(id).orEmpty()
    fun toggleQuickFavorite(track: QueueTrack) = core?.toggleQuickFavorite(track)
    fun addTrackToPlaylist(playlistId: Long, track: QueueTrack) =
        core?.addTrackToPlaylist(playlistId, track)
    fun addTracksToPlaylist(playlistId: Long, tracks: List<QueueTrack>) =
        core?.addTracksToPlaylist(playlistId, tracks)
    fun addTracksToFavorites(tracks: List<QueueTrack>) =
        core?.addTracksToFavorites(tracks)
    fun addFolderToPlaylist(playlistId: Long, disk: Int, idx: Int, folderName: String, fullPath: String) =
        core?.addFolderToPlaylist(playlistId, disk, idx, folderName, fullPath)
    fun removeTrackFromPlaylist(playlistId: Long, index: UInt) =
        core?.removeTrackFromPlaylist(playlistId, index)
    fun validatePlaylist(playlistId: Long) = core?.validatePlaylist(playlistId)
    fun clearInvalidTracks(playlistId: Long) = core?.clearInvalidTracks(playlistId)

    fun playPlaylist(playlistId: Long, startIndex: UInt = 0u) =
        core?.playPlaylist(playlistId, startIndex)
    fun playDirTrack(dirName: String, tracks: List<QueueTrack>, startIndex: UInt) =
        core?.playDirTrack(dirName, tracks, startIndex)
    fun playQueueIndex(index: UInt) = core?.playQueueIndex(index)
    fun removeQueueIndex(index: UInt) = core?.removeQueueIndex(index)
    fun clearQueue() = core?.clearQueue()

    fun togglePlay() = core?.togglePlay()
    fun nextTrack() = core?.nextTrack()
    fun prevTrack() = core?.prevTrack()
    fun toggleMute() = core?.toggleMute()
    fun seek(sec: UInt) = core?.seek(sec)
    fun setVolume(vol: UByte) = core?.setVolume(vol)
    fun cyclePlayMode() = core?.cyclePlayMode()
    fun toggleCoverFace() = core?.toggleCoverFace()

    fun setDsdOutput(mode: DsdOutputMode) = core?.setDsdOutput(mode)
    fun toggleDsdSwap() = core?.toggleDsdSwap()
    fun toggleGapless() = core?.toggleGapless()
    fun setPcmFilter(index: UByte) = core?.setPcmFilter(index)
    fun setDsdFilter(index: UByte) = core?.setDsdFilter(index)
    fun toggleBacklight() = core?.toggleBacklight()
    fun standbyDevice() = core?.standbyDevice()
    fun clearDeviceSettings() = core?.clearDeviceSettings()
}
