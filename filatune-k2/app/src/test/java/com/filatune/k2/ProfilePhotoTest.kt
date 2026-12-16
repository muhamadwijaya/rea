package com.filatune.k2

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.filatune.k2.ui.account.CloudUser
import com.filatune.k2.ui.account.ProfilePhoto
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfilePhotoTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun googlePhotoIsRequestedAtTheWantedSize() {
        assertEquals(
            "https://lh3.googleusercontent.com/a/ACg8ocK=s256-c",
            ProfilePhoto.sizedGooglePhoto("https://lh3.googleusercontent.com/a/ACg8ocK=s96-c", 256),
        )
        assertEquals("https://lh3.googleusercontent.com/a/X=s256-c", ProfilePhoto.sizedGooglePhoto("https://lh3.googleusercontent.com/a/X=s96", 256))
        // URL lain tidak diubah.
        assertEquals("https://example.com/me.png", ProfilePhoto.sizedGooglePhoto("https://example.com/me.png", 256))
    }

    @Test
    fun ownPhotoReplacesInitialsAndCanBeRemoved() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val photo = ProfilePhoto(app, OkHttpClient(), scope)
            val picked = File(app.cacheDir, "picked.png").apply {
                outputStream().use { Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }

            // Belum masuk: foto tidak bisa dipasang.
            assertNotNull(photo.setCustom(Uri.fromFile(picked)))

            photo.onUser(CloudUser("uid/1", "a@example.com", "A", photoUrl = null))
            assertNull(photo.photo.value)
            assertNull(photo.setCustom(Uri.fromFile(picked)))
            val p = photo.photo.value!!
            assertTrue(p.custom)
            assertTrue(p.file.isFile)
            // Diperkecil dan disimpan sebagai JPEG di folder akun, nama file aman dari uid.
            val saved = android.graphics.BitmapFactory.decodeFile(p.file.path)
            assertEquals(512, maxOf(saved.width, saved.height))
            assertFalse(p.file.name.contains("/"))

            // Akun lain tidak memakai foto akun pertama.
            photo.onUser(CloudUser("uid-2", "b@example.com", "B"))
            assertNull(photo.photo.value)
            photo.onUser(CloudUser("uid/1", "a@example.com", "A"))
            assertTrue(photo.photo.value!!.custom)

            photo.clearCustom()
            val deadline = System.currentTimeMillis() + 5_000
            while (photo.photo.value != null && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertNull(photo.photo.value)
            assertFalse(p.file.exists())
        } finally {
            scope.cancel()
        }
    }
}
