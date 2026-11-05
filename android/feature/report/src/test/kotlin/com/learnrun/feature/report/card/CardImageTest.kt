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
import org.junit.Assume.assumeFalse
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
            // Robolectric NATIVE ImageDecoder는 Windows에서 "Not supported on Windows"로 실패한다. Linux(Jenkins)에서는 돈다.
            assumeFalse("Robolectric ImageDecoder는 Windows를 지원하지 않는다", File.separatorChar == '\\')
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
            // FileProvider는 경로 구분자를 '/'로 고정해 비교해 Windows `\` 경로를 찾지 못한다. Linux(Jenkins)에서는 돈다.
            assumeFalse("FileProvider는 Windows 경로 구분자를 지원하지 않는다", File.separatorChar == '\\')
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

    // MR !121 리뷰: 공유할 때마다 새 카드 id로 복사본이 쌓이지 않게 이전 복사본을 지운다.
    @Test
    fun `공유 복사본을 만들기 전에 이전 복사본을 지운다`() =
        runBlocking {
            val shareDir = File(context.cacheDir, "cards").apply { mkdirs() }
            val old = File(shareDir, "old.png").apply { writeBytes(byteArrayOf(1)) }
            File(context.filesDir, "cards/$cardId.png").apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf(2))
            }

            // FileProvider는 경로 설정을 프로세스 안에서 캐시해 Robolectric 테스트마다 바뀌는 cacheDir를 못 찾으므로 복사만 본다.
            requireNotNull(ShareLauncher.copyForShare(context, "cards/$cardId.png"))

            assertFalse(old.exists())
            assertEquals(listOf("$cardId.png"), shareDir.list()!!.toList())
        }

    // MR !121 리뷰: 앱 시작 정리. record_cards에 없는 보관 이미지와 공유용 복사본을 지운다.
    @Test
    fun `보관 이미지 중 카드 행에 없는 오래된 파일만 지운다`() =
        runBlocking {
            val store = FileCardImageStore(context)
            val dir = File(context.filesDir, "cards").apply { mkdirs() }
            val kept = File(dir, "kept.png").apply { writeBytes(byteArrayOf(1)) }
            val orphan = File(dir, "orphan.png").apply { writeBytes(byteArrayOf(2)) }
            val writing = File(dir, "writing.png").apply { writeBytes(byteArrayOf(3)) }
            val hourAgo = System.currentTimeMillis() - 60 * 60 * 1000
            kept.setLastModified(hourAgo)
            orphan.setLastModified(hourAgo)

            store.deleteUnreferenced(setOf("cards/kept.png"))

            assertTrue(kept.isFile)
            assertFalse(orphan.exists())
            // 저장 중(이미지를 쓰고 행을 넣기 전)일 수 있는 최근 파일은 남긴다.
            assertTrue(writing.isFile)
            assertTrue(store.exists("cards/kept.png"))
            assertFalse(store.exists("cards/orphan.png"))
        }

    @Test
    fun `공유용 복사본을 비운다`() =
        runBlocking {
            val shareDir = File(context.cacheDir, "cards").apply { mkdirs() }
            File(shareDir, "a.png").writeBytes(byteArrayOf(1))
            File(shareDir, "b.png").writeBytes(byteArrayOf(2))

            FileCardImageStore(context).clearShareCopies()

            assertTrue(shareDir.list().isNullOrEmpty())
        }

    @Test
    fun `보관 파일이 없으면 공유하지 않는다`() =
        runBlocking {
            assertNull(ShareLauncher.chooser(context, "cards/none.png"))
        }
}
