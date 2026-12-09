package msh.onechat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class UpdateException(message: String) : Exception(message)

/** Checks the GitHub releases of the (private) repo with a fine-grained token and installs a newer APK. */
object Updater {
    const val REPO = "MShemur/telegramOneChat"

    /** [code] = versionCode of the build (tag v1.<code>). [assetUrl] = API url of the .apk asset. */
    class Release(val versionName: String, val code: Int, val assetUrl: String)

    fun currentCode(ctx: Context): Long =
        PackageInfoCompat.getLongVersionCode(ctx.packageManager.getPackageInfo(ctx.packageName, 0))

    fun currentName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    private fun open(url: String, token: String?, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false // redirects are followed by hand, without the token
            connectTimeout = 15_000
            readTimeout = 30_000
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", accept)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "onechat-app")
        }

    /** Latest release with an APK, or null if the latest release is not an app build. */
    /** [token] may be blank: a public repo needs none (60 anonymous requests per hour are enough). */
    fun latest(token: String?): Release? {
        val c = open("https://api.github.com/repos/$REPO/releases/latest", token, "application/vnd.github+json")
        try {
            when (c.responseCode) {
                200 -> {}
                401 -> throw UpdateException("GitHub не принял токен (HTTP 401)")
                403, 429 -> throw UpdateException("GitHub временно ограничил запросы (HTTP ${c.responseCode})")
                404 -> throw UpdateException(
                    if (token.isNullOrBlank()) "Релиз не найден: нет сборок или репозиторий $REPO приватный (нужен токен)"
                    else "Релиз не найден: нет сборок или у токена нет доступа к $REPO"
                )
                else -> throw UpdateException("GitHub: HTTP ${c.responseCode}")
            }
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val name = o.getString("tag_name").removePrefix("v")
            val code = name.substringAfterLast('.').toIntOrNull() ?: return null
            val assets = o.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk")) return Release(name, code, a.getString("url"))
            }
            return null
        } finally {
            c.disconnect()
        }
    }

    fun download(ctx: Context, token: String?, rel: Release, onProgress: (Float) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "onechat-${rel.versionName}.apk")
        var url = rel.assetUrl
        var hops = 0
        while (true) {
            // GitHub answers with a redirect to its file storage, which must not get the token.
            val withToken = URL(url).host == "api.github.com"
            val c = open(url, if (withToken) token else null, "application/octet-stream")
            try {
                val rc = c.responseCode
                if (rc in 300..399) {
                    val loc = c.getHeaderField("Location") ?: throw UpdateException("GitHub: редирект без адреса")
                    if (++hops > 5) throw UpdateException("GitHub: слишком много редиректов")
                    url = URL(URL(url), loc).toString()
                    continue
                }
                if (rc != 200) throw UpdateException("Скачивание: HTTP $rc")
                val total = c.contentLengthLong
                c.inputStream.use { inp ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(done.toFloat() / total)
                        }
                    }
                }
                return f
            } finally {
                c.disconnect()
            }
        }
    }

    /** Opens the system installer. Returns false if the user first has to allow installs from this app. */
    fun install(ctx: Context, f: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }
}
