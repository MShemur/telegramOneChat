package msh.onechat

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("onechat", Context.MODE_PRIVATE)

    var apiId: Int
        get() = sp.getInt("apiId", 0)
        set(v) = sp.edit().putInt("apiId", v).apply()

    var apiHash: String
        get() = sp.getString("apiHash", "") ?: ""
        set(v) = sp.edit().putString("apiHash", v).apply()

    /** 0 = chat not chosen. */
    var chatId: Long
        get() = sp.getLong("chatId", 0L)
        set(v) = sp.edit().putLong("chatId", v).apply()

    /** Fine-grained GitHub token (Contents: read on the app repo) for update checks. */
    var ghToken: String
        get() = sp.getString("ghToken", "") ?: ""
        set(v) = sp.edit().putString("ghToken", v).apply()

    val hasKeys: Boolean get() = apiId != 0 && apiHash.isNotBlank()

    fun clearKeys() = sp.edit().remove("apiId").remove("apiHash").apply()
}
