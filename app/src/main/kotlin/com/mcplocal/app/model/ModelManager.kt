package com.mcplocal.app.model

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Imports user-selected `.litertlm` model files into app-private storage.
 *
 * Models are never bundled with the APK: the user downloads one from Hugging
 * Face (or any source) and imports it here. After import, inference is fully
 * offline.
 */
class ModelManager(private val context: Context) {

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    /** Returns the newest imported model file, or null when none exist yet. */
    fun findImportedModel(): File? =
        modelsDir.listFiles()?.maxByOrNull { it.lastModified() }

    /** All model files currently in private storage, newest first. */
    fun downloadedModels(): List<File> =
        modelsDir.listFiles()?.filter { it.extension == "litertlm" }?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    /**
     * Deletes [modelFile] and any leftover partial download next to it.
     *
     * @return true when the file was actually removed.
     */
    fun delete(modelFile: File): Boolean {
        File(modelFile.parentFile, modelFile.name + ".part").delete()
        return modelFile.delete()
    }

    /** Where downloaded models live; exposed for the downloader. */
    fun targetDir(): File = modelsDir

    /**
     * Copies the content behind [uri] into [modelsDir] using its display name.
     *
     * @return the imported file.
     * @throws IOException when the stream cannot be opened or copied.
     */
    suspend fun importFromUri(uri: Uri): File = withContext(Dispatchers.IO) {
        // Never trust a provider-supplied name as a path.
        val target = File(modelsDir, File(resolveDisplayName(uri)).name.ifBlank { "imported-model.litertlm" })
        // Copy beside the target and rename, so a failed or cancelled import can't leave a half file that looks like a model.
        val temp = File(modelsDir, target.name + ".import")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IOException("Cannot open selected file: $uri")
            target.delete()
            if (!temp.renameTo(target)) throw IOException("Could not save ${target.name}")
        } finally {
            temp.delete()
        }
        target
    }

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIndex >= 0) {
                    cursor.getString(nameIndex)?.let { return it }
                }
            }
        // Fallback for providers that do not expose a display name.
        return "imported-model.litertlm"
    }
}
