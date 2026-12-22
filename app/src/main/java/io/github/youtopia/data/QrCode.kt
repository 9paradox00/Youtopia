package io.github.youtopia.data

import androidx.core.net.toUri

/**
 * What a QR code says.
 *
 * @property text as it's to be shown
 * @property link where it leads, null if it's only a text
 * @property site whose address it is, null if it's only a text
 */
data class QrCode(val text: String, val link: TextLink.Target?, val site: String?) {
    companion object {
        private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)

        /** Null if there's nothing in it. */
        fun of(content: String): QrCode? {
            val text = content.trim().ifEmpty { return null }
            val address = when {
                // An address with these in it would be shown as something that it isn't.
                text.any { it.isWhitespace() || it.isISOControl() || it.category == CharCategory.FORMAT } -> null
                // They're often in capitals, which take less room in the code.
                SCHEME.containsMatchIn(text) -> text.toUri().normalizeScheme().toString()
                text.startsWith("www.", ignoreCase = true) -> "https://$text"
                else -> null
            }
            // The part that's the site's own: what's before an @ in an address may pretend to be another.
            val site = address?.toUri()?.host?.lowercase()?.removePrefix("www.")?.ifEmpty { null }
            if (site == null) return QrCode(text.filter { it == '\n' || !it.isISOControl() && it.category != CharCategory.FORMAT }, null, null)
            // Another site's address may have one of YouTube's in it.
            val onYouTube = if (site == "youtu.be" || site == "youtube.com" || site.endsWith(".youtube.com")) YouTubeLink.find(address) else null
            return QrCode(address, onYouTube?.let(TextLink.Target::YouTube) ?: TextLink.Target.Web(address), site)
        }
    }
}
