package com.apkforge.pro.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.apkforge.pro.core.Files2
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Runs one background task at a time; a failure is logged instead of crashing the app. */
fun AppState.runTask(label: String, block: suspend () -> Unit) = runThen(label, block) { }

/** Like [runTask]; [then] runs after the busy state is cleared, so it may start another task. */
fun <T> AppState.runThen(label: String, block: suspend () -> T, then: (T) -> Unit) {
    val s = scope ?: return
    if (busy) return
    busy = true
    busyLabel = label
    s.launch {
        var result: Result<T>? = null
        try {
            result = Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log("ERROR: $label ${e.message ?: e.javaClass.simpleName}")
        } finally {
            busy = false
        }
        result?.onSuccess(then)
    }
}

private fun safeName(name: String) = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").trim('.', ' ').ifBlank { "file" }

/** Copies a picked document into the cache under its own name. Call off the main thread. */
fun copyUriToCache(ctx: Context, uri: Uri): File {
    var name = "picked.apk"
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) name = c.getString(0) ?: name
    }
    val dir = File(ctx.cacheDir, "picked/${System.nanoTime()}").apply { mkdirs() }
    val out = File(dir, safeName(name))
    val input = ctx.contentResolver.openInputStream(uri) ?: error("Cannot open the selected file")
    input.use { i -> out.outputStream().use { i.copyTo(it) } }
    return out
}

/** Copies a folder chosen with the system picker into [dest]. The original is not modified later. */
fun importTree(ctx: Context, tree: Uri, dest: File) {
    val resolver = ctx.contentResolver
    val columns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE
    )
    fun walk(id: String, dir: File) {
        dir.mkdirs()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cursor = resolver.query(children, columns, null, null, null) ?: error("Cannot list folder")
        cursor.use { c ->
            while (c.moveToNext()) {
                val childId = c.getString(0)
                val out = Files2.safeResolve(dir, c.getString(1))
                if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    walk(childId, out)
                } else {
                    val doc = DocumentsContract.buildDocumentUriUsingTree(tree, childId)
                    val input = resolver.openInputStream(doc) ?: error("Cannot read ${out.name}")
                    input.use { i -> out.outputStream().use { i.copyTo(it) } }
                }
            }
        }
    }
    walk(DocumentsContract.getTreeDocumentId(tree), dest)
}

fun zipFolder(source: File, out: File) {
    out.parentFile?.mkdirs()
    ZipOutputStream(out.outputStream().buffered()).use { zip ->
        source.walkTopDown().filter { it.isFile }.forEach { f ->
            zip.putNextEntry(ZipEntry(f.relativeTo(source).invariantSeparatorsPath))
            f.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }
}
