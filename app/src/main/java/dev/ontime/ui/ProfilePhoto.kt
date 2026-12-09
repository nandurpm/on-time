package dev.ontime.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import dev.ontime.R
import dev.ontime.cloud.Cloud
import dev.ontime.data.Profile
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ProfilePhoto(location: String, size: Dp = 80.dp, fallback: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val bitmap by
        produceState<Bitmap?>(null, location) {
            val uri = Uri.parse(location)
            value =
                withContext(Dispatchers.IO) { runCatching { thumbnail(context, uri) }.getOrNull() }
        }
    val photo = bitmap
    if (photo == null) fallback() else {
        Image(
            photo.asImageBitmap(),
            "Profile photograph",
            Modifier.size(size).clip(CircleShape),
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

@Composable
internal fun ProfileAvatar(profile: Profile, size: Dp) {
    val context = LocalContext.current
    val generation by Cloud.profilePhotoSession.collectAsState()
    key(generation) {
        val cloudPhoto by produceState<Bitmap?>(null, context, generation) {
            Cloud.profilePhoto(context, generation) { value = it }
        }
        val cloudOrPlaceholder: @Composable () -> Unit = {
            val photo = cloudPhoto
            if (photo == null) DefaultProfilePhoto(size)
            else Image(
                photo.asImageBitmap(), "Profile photograph",
                Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop,
            )
        }
        if (profile.photo.isBlank()) cloudOrPlaceholder()
        else ProfilePhoto(profile.photo, size, cloudOrPlaceholder)
    }
}

@Composable
private fun DefaultProfilePhoto(size: Dp) {
    Image(
        painter = painterResource(R.drawable.default_profile_avatar),
        contentDescription = null,
        modifier = Modifier.size(size).clip(CircleShape),
        contentScale = ContentScale.Crop,
    )
}
