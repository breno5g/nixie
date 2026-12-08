package dev.breno5g.nixie

import java.util.Locale

/** The languages Nixie speaks (res/xml/locales_config.xml), and how the phone's language maps onto them. */
object AppLanguage {
    /** BCP 47 tags, English first. */
    val TAGS = listOf("en", "pt-BR")

    /** The tag the app shows for a phone language: the same language if Nixie has it, else English. */
    fun resolve(phoneLanguage: String): String = TAGS.firstOrNull { it.substringBefore('-') == phoneLanguage } ?: TAGS.first()

    /** Whether Nixie speaks this phone language at all. */
    fun speaks(phoneLanguage: String) = TAGS.any { it.substringBefore('-') == phoneLanguage }

    /** A language's name in that language, capitalised: "English", "Português", "Español". */
    fun nameOf(tag: String): String = Locale.forLanguageTag(tag).let { it.getDisplayLanguage(it).replaceFirstChar { c -> c.titlecase(it) } }
}
