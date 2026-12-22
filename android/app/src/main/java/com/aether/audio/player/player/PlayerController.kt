@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.aether.audio.player.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.aether.audio.player.model.Track
import com.aether.audio.player.playback.PlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.max
import kotlin.random.Random

private const val NATIVE_QUEUE_LIMIT = 128

data class PlayerUiState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val boundedQueue: Boolean = false,
    val volume: Float = 1f,
    val playbackRate: Float = 1f,
    val leftMeterDb: Float = -60f,
    val rightMeterDb: Float = -60f,
    val peakMeterDb: Float = -60f,
    val clipping: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Compose-facing adapter for the native ExoPlayer. It deliberately does not
 * create a second player or a Web Audio graph: the media session and Studio
 * both use the same PlaybackManager instance.
 */
@OptIn(UnstableApi::class)
class PlayerController(
    context: Context,
    private val manager: PlaybackManager = PlaybackManager.get(context),
) {
    private val player = manager.getPlayer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var positionJob: Job? = null
    private var changingQueue = false
    private var trackResolver: (String) -> Track? = { null }

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val managerListener = object : PlaybackManager.Listener {
        override fun onError(message: String) {
            _state.value = _state.value.copy(errorMessage = message)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && !changingQueue && _state.value.boundedQueue) {
                val state = _state.value
                val nextIndex = if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                    state.currentIndex
                } else {
                    nextBoundedIndex(state)
                }
                if (nextIndex >= 0) playTracks(state.queue, nextIndex)
            }
            syncFromPlayer()
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.value = _state.value.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = error.message ?: "Playback error",
            )
            stopPositionUpdates()
        }
    }

    init {
        player.addListener(listener)
        manager.addListener(managerListener)
        syncFromPlayer()
    }

    fun setTrackResolver(resolver: (String) -> Track?) {
        trackResolver = resolver
        syncFromPlayer()
    }

    /** Kept as a explicit lifecycle hook for MainActivity; no bridge connection is needed. */
    fun connect() {
        syncFromPlayer()
    }

    fun release() {
        positionJob?.cancel()
        player.removeListener(listener)
        manager.removeListener(managerListener)
        scope.cancel()
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        changingQueue = true
        try {
            val index = startIndex.coerceIn(0, tracks.lastIndex)
            val bounded = tracks.size > NATIVE_QUEUE_LIMIT
            // Keep the complete library in the lazy Compose model, but never hand
            // an unbounded queue to ExoPlayer on a large library.
            val nativeTracks = if (bounded) listOf(tracks[index]) else tracks
            val nativeIndex = if (bounded) 0 else index
            val items = nativeTracks.map { it.toMediaItem() }
            val repeatMode = _state.value.repeatMode
            _state.value = _state.value.copy(
                queue = tracks,
                currentIndex = index,
                boundedQueue = bounded,
                currentTrack = tracks[index],
                positionMs = 0L,
                durationMs = tracks[index].durationMs,
                errorMessage = null,
            )
            // A single-item bounded queue must report its end so the controller
            // can advance through the library instead of repeating that item.
            manager.setPauseAtEndOfMediaItems(bounded)
            player.repeatMode = if (bounded) Player.REPEAT_MODE_OFF else repeatMode
            manager.playQueue(items, nativeIndex, 0L)
        } finally {
            changingQueue = false
        }
    }

    fun playTrack(track: Track, queue: List<Track> = listOf(track)) {
        val actualQueue = if (queue.any { it.id == track.id }) queue else listOf(track)
        val index = actualQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playTracks(actualQueue, index)
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            manager.pause()
            return
        }
        if (player.mediaItemCount == 0 && _state.value.queue.isNotEmpty()) {
            playTracks(_state.value.queue, _state.value.currentIndex.coerceAtLeast(0))
        } else {
            manager.play()
        }
    }

    fun seekTo(positionMs: Long) {
        manager.seek(positionMs)
    }

    fun seekToIndex(index: Int) {
        val state = _state.value
        if (state.boundedQueue && index in state.queue.indices) {
            playTracks(state.queue, index)
            return
        }
        if (index !in 0 until player.mediaItemCount) return
        player.seekToDefaultPosition(index)
        manager.play()
    }

    fun next() {
        val state = _state.value
        if (state.boundedQueue) {
            val nextIndex = nextBoundedIndex(state)
            if (nextIndex >= 0) playTracks(state.queue, nextIndex)
            return
        }
        if (player.mediaItemCount > 0) player.seekToNextMediaItem()
    }

    fun previous() {
        if (player.currentPosition > 3000L) {
            player.seekTo(0L)
            return
        }
        val state = _state.value
        if (state.boundedQueue) {
            val previousIndex = previousBoundedIndex(state)
            if (previousIndex >= 0) playTracks(state.queue, previousIndex)
            return
        }
        if (player.mediaItemCount > 0) player.seekToPreviousMediaItem()
    }

    fun toggleShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    fun cycleRepeatMode() {
        val bounded = _state.value.boundedQueue
        val current = if (bounded) _state.value.repeatMode else player.repeatMode
        val next = when (current) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        _state.value = _state.value.copy(repeatMode = next)
        if (bounded) {
            manager.setPauseAtEndOfMediaItems(true)
            player.repeatMode = Player.REPEAT_MODE_OFF
        } else {
            player.repeatMode = next
        }
    }

    fun addToQueue(track: Track) {
        if (_state.value.boundedQueue) {
            _state.value = _state.value.copy(queue = _state.value.queue + track)
            return
        }
        player.addMediaItem(track.toMediaItem())
        _state.value = _state.value.copy(queue = _state.value.queue + track)
        if (player.playbackState == Player.STATE_IDLE) manager.play()
    }

    fun setVolume(volume: Float) {
        manager.setVolume(volume.coerceIn(0f, 1f))
    }

    fun setPlaybackRate(rate: Float) {
        manager.setPlaybackRate(rate.coerceIn(0.5f, 3f))
    }

    fun stop() {
        manager.stop()
        _state.value = PlayerUiState()
    }

    private fun syncFromPlayer() {
        val mediaId = player.currentMediaItem?.mediaId
        val current = resolveTrack(mediaId) ?: trackFromMetadata()
        val duration = player.duration.takeIf { it > 0L } ?: current?.durationMs ?: 0L
        val currentIndex = if (_state.value.boundedQueue && current != null) {
            _state.value.queue.indexOfFirst { it.id == current.id }
                .takeIf { it >= 0 } ?: _state.value.currentIndex
        } else {
            player.currentMediaItemIndex
        }
        val meter = manager.getMeter()
        _state.value = _state.value.copy(
            currentTrack = current ?: _state.value.currentTrack?.takeIf { player.mediaItemCount > 0 },
            isPlaying = player.isPlaying,
            isBuffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = duration,
            shuffleEnabled = player.shuffleModeEnabled,
            repeatMode = if (_state.value.boundedQueue) _state.value.repeatMode else player.repeatMode,
            currentIndex = currentIndex,
            volume = manager.getVolume(),
            playbackRate = manager.getPlaybackRate(),
            leftMeterDb = amplitudeDb(meter.left),
            rightMeterDb = amplitudeDb(meter.right),
            peakMeterDb = amplitudeDb(meter.peak),
            clipping = meter.overloaded,
        )
        if (player.isPlaying) startPositionUpdates() else stopPositionUpdates()
    }

    private fun nextBoundedIndex(state: PlayerUiState): Int {
        val size = state.queue.size
        if (size == 0) return -1
        val current = state.currentIndex.coerceIn(0, size - 1)
        if (state.shuffleEnabled && size > 1) return randomOtherIndex(state, current)
        val next = current + 1
        return when {
            next < size -> next
            state.repeatMode == Player.REPEAT_MODE_ALL -> 0
            else -> -1
        }
    }

    private fun previousBoundedIndex(state: PlayerUiState): Int {
        val size = state.queue.size
        if (size == 0) return -1
        val current = state.currentIndex.coerceIn(0, size - 1)
        if (state.shuffleEnabled && size > 1) return randomOtherIndex(state, current)
        val previous = current - 1
        return when {
            previous >= 0 -> previous
            state.repeatMode == Player.REPEAT_MODE_ALL -> size - 1
            else -> current
        }
    }

    private fun randomOtherIndex(state: PlayerUiState, current: Int): Int {
        val candidates = state.queue.indices.filter { it != current }
        if (candidates.isEmpty()) return current
        return candidates[Random.Default.nextInt(candidates.size)]
    }

    private fun resolveTrack(mediaId: String?): Track? {
        if (mediaId == null) return null
        _state.value.queue.firstOrNull { it.id.toString() == mediaId }?.let { return it }
        return trackResolver(mediaId)
    }

    private fun trackFromMetadata(): Track? {
        val item = player.currentMediaItem ?: return null
        val metadata = item.mediaMetadata
        val id = item.mediaId.toLongOrNull() ?: return null
        return Track(
            id = id,
            title = metadata.title?.toString().orEmpty().ifBlank { "Unknown track" },
            artist = metadata.artist?.toString().orEmpty(),
            album = metadata.albumTitle?.toString().orEmpty(),
            albumId = 0L,
            durationMs = player.duration.takeIf { it > 0L } ?: 0L,
            contentUri = item.localConfiguration?.uri?.toString().orEmpty(),
            artworkUri = metadata.artworkUri?.toString().orEmpty(),
        )
    }

    private fun startPositionUpdates() {
        if (positionJob?.isActive == true) return
        positionJob = scope.launch {
            while (isActive) {
                if (!player.isPlaying) break
                val meter = manager.getMeter()
                _state.value = _state.value.copy(
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.takeIf { it > 0L } ?: _state.value.durationMs,
                    leftMeterDb = amplitudeDb(meter.left),
                    rightMeterDb = amplitudeDb(meter.right),
                    peakMeterDb = amplitudeDb(meter.peak),
                    clipping = meter.overloaded,
                )
                delay(250L)
            }
        }
    }

    private fun stopPositionUpdates() {
        positionJob?.cancel()
        positionJob = null
    }

    private fun amplitudeDb(amplitude: Double): Float {
        val value = 20.0 * ln(max(amplitude, 1e-6)) / ln(10.0)
        return value.coerceIn(-60.0, 6.0).toFloat()
    }
}

fun Track.toMediaItem(): MediaItem {
    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(displayArtist)
        .setAlbumTitle(displayAlbum)
        .apply {
            if (artworkUri.isNotBlank()) setArtworkUri(Uri.parse(artworkUri))
        }
        .build()
    return MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(contentUri)
        .setMediaMetadata(metadata)
        .build()
}
