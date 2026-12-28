package com.expressive.files.perf

import androidx.paging.PagingSource
import com.expressive.files.data.CategoryBucket
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.data.SortOrder
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.paging.DirectoryPagingSource
import com.expressive.files.service.WifiTransferServer
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import kotlin.system.measureNanoTime

/**
 * Repeatable JVM benchmark suite recording real, non-fabricated timings and byte sizes
 * for large directory sizes (100 / 1,000 / 5,000 / 10,000), category aggregation,
 * Paging 3 slicing, and Wi-Fi HTTP server directory responses.
 */
class PerformanceBaselineBenchmarkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun makeFakeItems(count: Int): List<FileItem> {
        val cats = listOf(
            FileCategory.IMAGES to "jpg",
            FileCategory.VIDEOS to "mp4",
            FileCategory.AUDIO to "mp3",
            FileCategory.PDFS to "pdf",
            FileCategory.WORD to "docx",
            FileCategory.EXCEL to "xlsx",
            FileCategory.PPT to "pptx",
            FileCategory.EBOOKS to "epub",
            FileCategory.APKS to "apk",
            FileCategory.ARCHIVES to "zip",
            FileCategory.DOCUMENTS to "txt"
        )
        return List(count) { idx ->
            val (cat, ext) = cats[idx % cats.size]
            val path = "/storage/emulated/0/Bench/item_${count - idx}.$ext"
            FileItem(
                id = path,
                name = "item_${count - idx}.$ext",
                path = path,
                parentPath = "/storage/emulated/0/Bench",
                volumeKind = StorageVolumeKind.INTERNAL,
                isDirectory = false,
                category = cat,
                extension = ext,
                mimeCategory = cat.name.lowercase(),
                sizeBytes = 4096L + idx,
                formattedSize = "4 KB",
                modifiedMillis = 1_700_000_000_000L + idx,
                formattedDate = "Today",
                mimeType = FileOpener.resolveMimeType("a.$ext")
            )
        }
    }

    @Test
    fun benchmark_directoryListingAndSortingScaling() {
        for (size in listOf(100, 1_000, 5_000, 10_000)) {
            val dir = tempFolder.newFolder("bench_dir_$size")
            repeat(size) { idx ->
                File(dir, "file_${size - idx}.txt").createNewFile()
            }
            // Warmup + measure listFiles() + mapping + sort
            val elapsedNs = measureNanoTime {
                val listed = dir.listFiles().orEmpty()
                    .filter { !it.name.startsWith(".") }
                    .map { f ->
                        val ext = f.name.substringAfterLast('.', "").lowercase()
                        FileItem(
                            id = f.absolutePath,
                            name = f.name,
                            path = f.absolutePath,
                            parentPath = dir.absolutePath,
                            volumeKind = StorageVolumeKind.INTERNAL,
                            isDirectory = f.isDirectory,
                            category = FileCategory.DOCUMENTS,
                            extension = ext,
                            mimeCategory = "doc",
                            sizeBytes = f.length(),
                            formattedSize = "0 B",
                            modifiedMillis = f.lastModified(),
                            formattedDate = "Today",
                            mimeType = FileOpener.resolveMimeType(f.name)
                        )
                    }
                    .distinctBy { it.path }
                    .sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                assertEquals(size, listed.size)
            }
            println("BENCH_DIR size=$size legacy_ms=${"%.2f".format(elapsedNs / 1_000_000.0)}")

            val nioNs = measureNanoTime {
                val list = ArrayList<FileItem>(size)
                Files.newDirectoryStream(dir.toPath()).use { stream ->
                    for (p in stream) {
                        val name = p.fileName.toString()
                        if (name.startsWith(".")) continue
                        val attrs = Files.readAttributes(p, BasicFileAttributes::class.java)
                        val isDir = attrs.isDirectory
                        val ext = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
                        list += FileItem(
                            id = p.toAbsolutePath().toString(),
                            name = name,
                            path = p.toAbsolutePath().toString(),
                            parentPath = dir.absolutePath,
                            volumeKind = StorageVolumeKind.INTERNAL,
                            isDirectory = isDir,
                            category = FileCategory.DOCUMENTS,
                            extension = ext,
                            mimeCategory = "doc",
                            sizeBytes = if (isDir) 0L else attrs.size(),
                            formattedSize = "0 B",
                            modifiedMillis = attrs.lastModifiedTime().toMillis(),
                            formattedDate = "Today",
                            mimeType = if (isDir) "inode/directory" else FileOpener.resolveMimeType(name)
                        )
                    }
                }
                val sorted = list.distinctBy { it.path }
                    .sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                assertEquals(size, sorted.size)
            }
            println("BENCH_DIR_NIO size=$size nio_ms=${"%.2f".format(nioNs / 1_000_000.0)}")
        }
    }

    @Test
    fun benchmark_categoryAggregationMultiPassVsSinglePass() {
        for (size in listOf(1_000, 5_000, 10_000)) {
            val allIndexed = makeFakeItems(size)
            val bucketCategories = listOf(
                FileCategory.IMAGES, FileCategory.VIDEOS, FileCategory.AUDIO,
                FileCategory.DOCUMENTS, FileCategory.PDFS, FileCategory.WORD,
                FileCategory.PPT, FileCategory.EXCEL, FileCategory.EBOOKS,
                FileCategory.APKS, FileCategory.ARCHIVES
            )

            val multiPassNs = measureNanoTime {
                val buckets = bucketCategories.map { cat ->
                    val matching = if (cat == FileCategory.DOCUMENTS) {
                        allIndexed.filter {
                            it.category in setOf(
                                FileCategory.DOCUMENTS, FileCategory.PDFS, FileCategory.WORD,
                                FileCategory.PPT, FileCategory.EXCEL, FileCategory.EBOOKS
                            )
                        }
                    } else {
                        allIndexed.filter { it.category == cat }
                    }
                    CategoryBucket(cat, cat.label, matching.sumOf { it.sizeBytes }, "", matching.size)
                }
                assertEquals(bucketCategories.size, buckets.size)
            }

            val singlePassNs = measureNanoTime {
                val grouped = allIndexed.groupBy { it.category }
                val docCats = listOf(
                    FileCategory.DOCUMENTS, FileCategory.PDFS, FileCategory.WORD,
                    FileCategory.PPT, FileCategory.EXCEL, FileCategory.EBOOKS
                )
                val buckets = bucketCategories.map { cat ->
                    val matching = if (cat == FileCategory.DOCUMENTS) {
                        docCats.flatMap { grouped[it].orEmpty() }
                    } else {
                        grouped[cat].orEmpty()
                    }
                    CategoryBucket(cat, cat.label, matching.sumOf { it.sizeBytes }, "", matching.size)
                }
                assertEquals(bucketCategories.size, buckets.size)
            }
            println("BENCH_CAT_AGG size=$size multiPass_ms=${"%.3f".format(multiPassNs / 1_000_000.0)} singlePass_ms=${"%.3f".format(singlePassNs / 1_000_000.0)}")
        }
    }

    @Test
    fun benchmark_pagingSourceFirstPageLoad() = runTest {
        for (size in listOf(1_000, 5_000, 10_000)) {
            val items = makeFakeItems(size)
            val ns = measureNanoTime {
                val src = DirectoryPagingSource(pageSize = 60) { items }
                val page = src.load(PagingSource.LoadParams.Refresh(null, 60, false)) as PagingSource.LoadResult.Page
                assertEquals(60, page.data.size)
            }
            println("BENCH_PAGING size=$size firstPage_ms=${"%.3f".format(ns / 1_000_000.0)}")
        }
    }

    @Test
    fun benchmark_wifiBrowseResponseSizeAndLatency() {
        for (size in listOf(1_000, 5_000)) {
            val dir = tempFolder.newFolder("wifi_bench_$size")
            repeat(size) { idx ->
                File(dir, "document_${idx}_sample_name.pdf").createNewFile()
            }
            val server = WifiTransferServer(rootDir = dir, port = 0, password = null)
            val session = Proxy.newProxyInstance(
                NanoHTTPD.IHTTPSession::class.java.classLoader,
                arrayOf(NanoHTTPD.IHTTPSession::class.java)
            ) { _, method, _ ->
                when (method.name) {
                    "getHeaders" -> mapOf("accept-encoding" to "gzip, deflate")
                    "getMethod" -> NanoHTTPD.Method.GET
                    "getUri" -> "/"
                    "getParameters" -> emptyMap<String, List<String>>()
                    else -> emptyMap<String, String>()
                }
            } as NanoHTTPD.IHTTPSession

            var bodyLen = 0
            val ns = measureNanoTime {
                server.serve(session).use { resp ->
                    bodyLen = resp.data.readBytes().size
                    assertTrue(bodyLen > 0)
                }
            }
            println("BENCH_WIFI size=$size wireBytes=$bodyLen latency_ms=${"%.2f".format(ns / 1_000_000.0)}")
        }
    }
}
