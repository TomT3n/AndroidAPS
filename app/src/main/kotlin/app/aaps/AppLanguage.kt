package app.aaps

import app.aaps.core.interfaces.resources.LanguageTag

/**
 * The language Android should show AAPS in, as a BCP 47 tag, or null for the phone's language.
 *
 * [stored] is the AAPS language setting (`StringKey.GeneralLanguage`), with its old values fixed up by
 * [LanguageTag]. The home page is in Norwegian, so the setting counts in simple mode too: else the two would differ.
 */
internal fun appLanguageTag(stored: String): String? = LanguageTag.of(stored)
