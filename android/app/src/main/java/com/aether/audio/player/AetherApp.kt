@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.aether.audio.player

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.aether.audio.player.model.MusicRepository
import com.aether.audio.player.player.PlayerController
import com.aether.audio.player.player.StudioController
import com.aether.audio.player.playback.PlaybackManager

@OptIn(UnstableApi::class)
class AetherApp : Application() {
    lateinit var repository: MusicRepository
        private set
    lateinit var playbackManager: PlaybackManager
        private set
    lateinit var playerController: PlayerController
        private set
    lateinit var studioController: StudioController
        private set

    override fun onCreate() {
        super.onCreate()
        repository = MusicRepository(this)
        playbackManager = PlaybackManager.get(this)
        playerController = PlayerController(this, playbackManager)
        studioController = StudioController(this, playbackManager)
        playerController.setTrackResolver { mediaId ->
            mediaId.toLongOrNull()?.let { id -> repository.tracks.value.find { it.id == id } }
        }
    }
}
