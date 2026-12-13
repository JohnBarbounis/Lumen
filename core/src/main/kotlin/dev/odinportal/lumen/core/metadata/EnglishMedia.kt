package dev.odinportal.lumen.core.metadata

/** SteamGridDB marks each image with its language. */
object EnglishMedia {
    /** SteamGridDB's language for the image: English, or none given (most logos and heroes carry no words). */
    fun isEnglishImage(language: String?): Boolean = language.isNullOrBlank() || language.equals("en", ignoreCase = true)
}
