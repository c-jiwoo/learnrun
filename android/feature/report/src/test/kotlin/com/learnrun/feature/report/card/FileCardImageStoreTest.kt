package com.learnrun.feature.report.card

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.card.CardPhotoFiles
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.UUID

// T257: 사진만 담은 이미지(cards/{id}-photo.webp)는 같은 id의 합성 PNG가 남아 있을 때만 시작 정리에서 남고,
// 쓰기에 실패하면 반쯤 쓴 파일을 지우고 Failure를 돌려준다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class FileCardImageStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = FileCardImageStore(context)
    private val cards = File(context.filesDir, CardImageStore.DIRECTORY)

    private val kept = id(1)
    private val orphan = id(2)
    private val recent = id(3)

    @Before fun setUp() {
        cards.mkdirs()
    }

    @After fun tearDown() {
        cards.deleteRecursively()
    }

    @Test fun `시작 정리는 PNG가 남은 카드의 사진 파일만 남기고 고아 사진 파일은 지운다`() =
        runTest {
            val old = System.currentTimeMillis() - HOUR_MS
            val keptPng = file(CardImageStore.pathFor(kept), old)
            val keptPhoto = file(CardPhotoFiles.pathFor(kept), old)
            val orphanPng = file(CardImageStore.pathFor(orphan), old)
            val orphanPhoto = file(CardPhotoFiles.pathFor(orphan), old)

            store.deleteUnreferenced(setOf(CardImageStore.pathFor(kept)))

            assertTrue(keptPng.isFile)
            assertTrue(keptPhoto.isFile)
            assertFalse(orphanPng.exists())
            assertFalse(orphanPhoto.exists())
        }

    @Test fun `방금 쓴 사진 파일은 행이 아직 없어도 남긴다`() =
        runTest {
            val photo = file(CardPhotoFiles.pathFor(recent), System.currentTimeMillis())

            store.deleteUnreferenced(emptySet())

            assertTrue(photo.isFile)
        }

    @Test fun `사진 이미지를 쓰면 카드 id 경로를 돌려준다`() =
        runTest {
            val result = store.writePhoto(kept, CardPhoto { it.write("webp".toByteArray()) })

            assertEquals(DomainResult.Success(CardPhotoFiles.pathFor(kept)), result)
            assertEquals("webp", File(context.filesDir, CardPhotoFiles.pathFor(kept)).readText())
        }

    @Test fun `사진 이미지를 쓰다 실패하면 파일을 지우고 Failure를 돌려준다`() =
        runTest {
            val failures =
                listOf<(java.io.OutputStream) -> Unit>(
                    {
                        it.write(1)
                        throw IOException("disk")
                    },
                    {
                        it.write(1)
                        throw IllegalArgumentException("bitmap")
                    },
                    {
                        it.write(1)
                        throw OutOfMemoryError("oom")
                    },
                )
            failures.forEach { fail ->
                val result = store.writePhoto(orphan, CardPhoto { fail(it) })

                assertTrue(result is DomainResult.Failure)
                assertFalse(File(context.filesDir, CardPhotoFiles.pathFor(orphan)).exists())
            }
        }

    private fun file(
        path: String,
        modified: Long,
    ): File =
        File(context.filesDir, path).apply {
            writeText(path)
            setLastModified(modified)
        }

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-0000-0000-00000000000$n"))

    private companion object {
        const val HOUR_MS = 60 * 60 * 1000L
    }
}
