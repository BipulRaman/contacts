package `in`.bipul.contacts.ui.components

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Photos
import `in`.bipul.contacts.ui.theme.Depth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decoded contact photos, kept while they're on screen; keyed by photo version and size. */
class PhotoCache(private val photos: Photos) {
    private val cache = LruCache<String, ImageBitmap>(120)

    fun cached(key: String): ImageBitmap? = cache.get(key)

    suspend fun load(key: String, uid: String, px: Int): ImageBitmap? = cache.get(key) ?: withContext(Dispatchers.IO) {
        photos.bitmap(uid, px)?.asImageBitmap()?.also { cache.put(key, it) }
    }
}

val LocalPhotoCache = staticCompositionLocalOf<PhotoCache> { error("No PhotoCache") }

@Composable
fun rememberPhoto(contact: Contact, size: Dp): State<ImageBitmap?> {
    val cache = LocalPhotoCache.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val key = "${contact.uid}:${contact.photo}:$px"
    return produceState(if (contact.photo == 0L) null else cache.cached(key), key) {
        value = if (contact.photo == 0L) null else cache.load(key, contact.uid, px)
    }
}

/**
 * The avatar with a small eye-off badge when [hidden]: in lists of open and hidden contacts together
 * (All, Calls), the hidden ones stand out.
 */
@Composable
fun BadgedAvatar(contact: Contact, name: String, size: Dp, hidden: Boolean, modifier: Modifier = Modifier) {
    Box(modifier) {
        Avatar(contact, name, size)
        if (hidden) HiddenBadge(Modifier.align(Alignment.BottomEnd), size * 0.42f)
    }
}

/** The mark of a hidden contact: an eye-off glyph on an indigo disc, ringed in the background colour. */
@Composable
fun HiddenBadge(modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .padding(size / 12)
            .clip(CircleShape)
            .background(Depth.gradient(Depth.Hidden)),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(R.drawable.ic_visibility_off, null, Modifier.size(size * 0.58f), tint = Color.White)
    }
}

/** The contact's photo, else their initial on a gradient disc (a person glyph without a name). */
@Composable
fun Avatar(contact: Contact, name: String, size: Dp, modifier: Modifier = Modifier) {
    val photo = rememberPhoto(contact, size).value
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Depth.gradient(Depth.avatarColor(contact.uid.ifEmpty { name }))),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null) {
            Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.matchParentSize().background(Depth.gloss))
            val initial = initialOf(contact, name)
            if (initial != null) {
                Text(initial, color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Medium)
            } else {
                Glyph(R.drawable.ic_person, null, Modifier.size(size * 0.58f), tint = Color.White)
            }
        }
    }
}

private fun initialOf(contact: Contact, name: String): String? {
    if (!contact.hasName && contact.nickname.isBlank() && contact.company.isBlank()) return null
    val first = name.trim().firstOrNull { it.isLetterOrDigit() } ?: return null
    return first.uppercaseChar().toString()
}
