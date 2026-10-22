package com.learnrun.feature.report.card

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

// T069·T072·T074: 결과 PNG는 1080×1350이고 EXIF·좌표 문자열이 없다. 보관용은 files/cards/, 공유는 cacheDir/cards/ 복사본을
// FileProvider URI로 ACTION_SEND chooser에 넘긴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardImageTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cardId = Id(UUID.fromString("00000000-0000-4000-8000-0000000c0a7d"))

    private fun png(image: CardImage): ByteArray = ByteArrayOutputStream().also(image::writePng).toByteArray()

    /** 위치 EXIF가 붙은 JPEG 사진. */
    private fun photoWithLocation(): File {
        val file = File(context.cacheDir, "picked.jpg")
        val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "37/1,30/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "127/1,0/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            setAttribute(ExifInterface.TAG_MAKE, "LocationCam")
            saveAttributes()
        }
        return file
    }

    @Test
    fun `카드 PNG는 1080×1350으로 다시 그린다`() {
        val source = Bitmap.createBitmap(360, 450, Bitmap.Config.ARGB_8888)

        val bytes = png(BitmapCardImage(source))

        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertEquals(CardRenderer.WIDTH_PX, decoded.width)
        assertEquals(CardRenderer.HEIGHT_PX, decoded.height)
    }

    @Test
    fun `사진을 다시 그린 결과 PNG에는 EXIF와 좌표 문자열이 없다`() =
        runBlocking {
            val file = photoWithLocation()
            assertNotNull(ExifInterface(file.absolutePath).getAttribute(ExifInterface.TAG_GPS_LATITUDE))

            val photo = requireNotNull(CardPhotoDecoder.decode(context, Uri.fromFile(file)))
            val text = String(png(BitmapCardImage(photo)), Charsets.ISO_8859_1)

            listOf("Exif", "GPS", "LocationCam", "37/1", "127/1").forEach { assertFalse(it, text.contains(it)) }
            val out = File(context.cacheDir, "out.png").apply { writeBytes(png(BitmapCardImage(photo))) }
            assertNull(ExifInterface(out.absolutePath).getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        }

    @Test
    fun `보관용 이미지는 내부 저장소 files cards에 둔다`() =
        runBlocking {
            val store = FileCardImageStore(context)

            val path =
                (
                    store.write(
                        cardId,
                        BitmapCardImage(Bitmap.createBitmap(4, 5, Bitmap.Config.ARGB_8888)),
                    ) as DomainResult.Success
                ).value

            assertEquals("cards/$cardId.png", path)
            assertTrue(File(context.filesDir, path).isFile)
            store.delete(path)
            assertFalse(File(context.filesDir, path).exists())
        }

    @Test
    fun `공유는 cacheDir 복사본을 FileProvider URI로 ACTION_SEND chooser에 넘긴다`() =
        runBlocking {
            val stored = File(context.filesDir, "cards/$cardId.png").apply { parentFile?.mkdirs() }
            stored.writeBytes(png(BitmapCardImage(Bitmap.createBitmap(4, 5, Bitmap.Config.ARGB_8888))))

            val chooser = requireNotNull(ShareLauncher.chooser(context, "cards/$cardId.png"))

            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            @Suppress("DEPRECATION")
            val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertEquals(Intent.ACTION_SEND, send.action)
            assertEquals("image/png", send.type)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            @Suppress("DEPRECATION")
            val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
            assertEquals("content", uri.scheme)
            assertEquals("${context.packageName}.cards", uri.authority)
            val copy = File(File(context.cacheDir, "cards"), "$cardId.png")
            assertTrue(copy.isFile)
            assertTrue(stored.readBytes().contentEquals(copy.readBytes()))
        }

    @Test
    fun `보관 파일이 없으면 공유하지 않는다`() =
        runBlocking {
            assertNull(ShareLauncher.chooser(context, "cards/none.png"))
        }
}
