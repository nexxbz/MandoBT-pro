package com.mandobt

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Busca en GitHub (Releases) una versión más nueva y ofrece actualizar.
 * La versión nueva se publica sola cuando GitHub Actions compila (tag v1.0.N).
 */
object Updater {

    private fun toast(act: Activity, m: String) {
        act.runOnUiThread { Toast.makeText(act, m, Toast.LENGTH_LONG).show() }
    }

    fun check(act: Activity, manual: Boolean) {
        val repo = BuildConfig.GITHUB_REPO
        if (repo.isBlank() || repo.startsWith("TU_USUARIO")) {
            if (manual) toast(act, "Esta versión no sabe de qué repositorio actualizarse. Instala la que compila GitHub Actions.")
            return
        }
        thread(isDaemon = true) {
            try {
                val c = URL("https://api.github.com/repos/" + repo + "/releases/latest").openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.setRequestProperty("User-Agent", "MandoBT-Pro")
                c.connectTimeout = 8000
                c.readTimeout = 8000
                if (c.responseCode != 200) {
                    if (manual) toast(act, "No se pudo consultar GitHub (código " + c.responseCode + "). El repositorio debe ser público y tener una versión publicada.")
                    return@thread
                }
                val json = JSONObject(c.inputStream.bufferedReader().readText())
                val tag = json.optString("tag_name")
                val n = tag.substringAfterLast('.').filter { it.isDigit() }.toIntOrNull() ?: 0
                var found: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk")) {
                            found = a.optString("browser_download_url")
                            break
                        }
                    }
                }
                val url = found
                if (n > BuildConfig.VERSION_CODE && url != null) {
                    act.runOnUiThread { ask(act, tag, url) }
                } else if (manual) {
                    toast(act, "Ya tienes la última versión (" + BuildConfig.VERSION_NAME + ")")
                }
            } catch (e: Exception) {
                if (manual) toast(act, "No se pudo buscar actualizaciones: " + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun ask(act: Activity, tag: String, url: String) {
        AlertDialog.Builder(act)
            .setTitle("Actualización disponible")
            .setMessage("Hay una versión nueva de MandoBT-Pro (" + tag + ").\nTienes la " + BuildConfig.VERSION_NAME + ".\n\n¿Quieres actualizar ahora?")
            .setPositiveButton("Actualizar") { _, _ -> download(act, url) }
            .setNegativeButton("Ahora no", null)
            .show()
    }

    private fun download(act: Activity, url: String) {
        if (!act.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(act).setTitle("Permiso necesario")
                .setMessage("Para instalar la actualización, permite a MandoBT-Pro instalar apps. Activa el interruptor, vuelve atrás y toca «Actualizar» otra vez.")
                .setPositiveButton("Abrir ajustes") { _, _ ->
                    act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
                }
                .setNegativeButton("Cancelar", null)
                .show()
            return
        }
        val dlg = AlertDialog.Builder(act).setTitle("Descargando actualización").setMessage("0 %").setCancelable(false).show()
        thread(isDaemon = true) {
            try {
                val dir = act.getExternalFilesDir(null) ?: act.filesDir
                val f = File(dir, "MandoBT-Pro.apk")
                val c = URL(url).openConnection() as HttpURLConnection
                c.setRequestProperty("User-Agent", "MandoBT-Pro")
                c.connectTimeout = 10000
                c.readTimeout = 20000
                val total = c.contentLength
                c.inputStream.use { ins ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(32768)
                        var read = 0L
                        var last = -1
                        while (true) {
                            val r = ins.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            read += r
                            if (total > 0) {
                                val pc = (read * 100 / total).toInt()
                                if (pc != last) {
                                    last = pc
                                    act.runOnUiThread { dlg.setMessage(pc.toString() + " %") }
                                }
                            }
                        }
                    }
                }
                act.runOnUiThread {
                    dlg.dismiss()
                    install(act, f)
                }
            } catch (e: Exception) {
                act.runOnUiThread {
                    dlg.dismiss()
                    Toast.makeText(act, "No se pudo descargar: " + (e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun install(act: Activity, f: File) {
        val uri = FileProvider.getUriForFile(act, act.packageName + ".fileprovider", f)
        val i = Intent(Intent.ACTION_VIEW)
        i.setDataAndType(uri, "application/vnd.android.package-archive")
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        act.startActivity(i)
    }
}
