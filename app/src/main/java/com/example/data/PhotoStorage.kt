package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object PhotoStorage {
    suspend fun saveRoutinePhoto(context: Context, routineId: Long, sourceUri: Uri): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.filesDir, "routine_photos").apply { mkdirs() }
                dir.listFiles()?.filter { it.name.startsWith("routine_${routineId}_") }
                    ?.forEach { it.delete() }

                val destination = File(dir, "routine_${routineId}_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    destination.outputStream().use { output ->
                        input.copyTo(output)
                    }
                } ?: return@runCatching null
                destination.absolutePath
            }.getOrNull()
        }

    suspend fun deleteRoutinePhoto(path: String?) = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext
        runCatching { File(path).delete() }
    }
}
