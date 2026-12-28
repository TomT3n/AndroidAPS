package app.aaps.plugins.source.keys

import app.aaps.core.keys.interfaces.StringNonPreferenceKey

/** The Dexcom account of this phone. Not exported: the password can only be decrypted on the phone that stored it. */
enum class DexcomShareStringKey(
    override val key: String,
    override val defaultValue: String = "",
    override val exportable: Boolean = false
) : StringNonPreferenceKey {

    User("dexcom_share_user"),

    /** Encrypted with a key of the phone's key store. Never the plain password. */
    Password("dexcom_share_password_encrypted"),
    Region("dexcom_share_region")
}
