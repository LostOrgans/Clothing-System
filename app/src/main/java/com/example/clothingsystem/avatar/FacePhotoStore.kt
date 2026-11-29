package com.example.clothingsystem.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

class FacePhotoStore(private val context: Context) {
    private val file get() = File(context.filesDir, "face_photo.png")

    suspend fun save(uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val source = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return@withContext null
            val size = min(source.width, source.height)
            val x = (source.width - size) / 2
            val y = (source.height - size) / 2
            val square = Bitmap.createBitmap(source, x, y, size, size)
            val scaled = Bitmap.createScaledBitmap(square, 256, 256, true)
            file.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 90, it) }
            file.name
        } catch (e: Exception) {
            null
        }
    }

    suspend fun load(name: String?): Bitmap? = withContext(Dispatchers.IO) {
        if (name == null) return@withContext null
        runCatching { BitmapFactory.decodeFile(File(context.filesDir, name).absolutePath) }.getOrNull()
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) { file.delete() }
    }
}
