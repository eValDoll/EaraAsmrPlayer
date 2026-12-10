package com.asmr.player.ui.player

import android.app.Application
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.asmr.player.data.lyrics.EXTRA_ALBUM_WORK_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class PlayerAlbumDestinationTest {
    @Test
    fun localItemsCanOpenAlbumWithoutWorkNumber() {
        val item = mediaItem { putLong("album_id", 42L) }
        assertEquals(PlayerAlbumDestination(42L, null), item.playerAlbumDestination())
    }

    @Test
    fun onlineAndRestoredItemsUseTheirWorkNumber() {
        val online = mediaItem { putString(EXTRA_ALBUM_WORK_ID, " rj123456 ") }
        val restored = mediaItem { putString("rj_code", "rj123456") }
        assertEquals(PlayerAlbumDestination(null, "RJ123456"), online.playerAlbumDestination())
        assertEquals(online.playerAlbumDestination(), restored.playerAlbumDestination())
    }

    @Test
    fun itemsWithoutAlbumMetadataHaveNoDestination() {
        assertNull(MediaItem.EMPTY.playerAlbumDestination())
        assertNull(mediaItem { putString(EXTRA_ALBUM_WORK_ID, "local-folder") }.playerAlbumDestination())
    }

    private fun mediaItem(extras: Bundle.() -> Unit): MediaItem = MediaItem.Builder()
        .setMediaMetadata(MediaMetadata.Builder().setExtras(Bundle().apply(extras)).build())
        .build()
}
