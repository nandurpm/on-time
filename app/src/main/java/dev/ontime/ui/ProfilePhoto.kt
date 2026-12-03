package dev.ontime.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ProfilePhoto(location: String) {
    val context = LocalContext.current
    val bitmap by
        produceState<Bitmap?>(null, location) {
            val uri = Uri.parse(location)
            value =
                withContext(Dispatchers.IO) { runCatching { thumbnail(context, uri) }.getOrNull() }
        }
    bitmap?.let {
        Image(
            it.asImageBitmap(),
            "Profile photograph",
            Modifier.size(80.dp).clip(CircleShape),
            contentScale = ContentScale.Crop,
        )
    }
}

private fun thumbnail(context: Context, uri: Uri): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
    var sample = 1
    while (maxOf(opts.outHeight, opts.outWidth) / sample > 512) sample *= 2
    opts.inJustDecodeBounds = false
    opts.inSampleSize = sample
    return context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, opts)
    }
}
