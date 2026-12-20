package com.okhooni.daemoticon

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class StickerRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("da_emoticon_prefs", Context.MODE_PRIVATE)
    private val remoteRootDir = File(context.filesDir, "remote_packs")
    private val shareCacheDir = File(context.cacheDir, "stickers")

    fun getRemoteManifestUrl(): String {
        return prefs.getString(KEY_REMOTE_URL, "") ?: ""
    }

    fun setRemoteManifestUrl(url: String) {
        prefs.edit().putString(KEY_REMOTE_URL, url.trim()).apply()
    }

    fun loadAllPacks(): List<StickerPack> {
        val result = mutableListOf<StickerPack>()
        val seenPackIds = mutableSetOf<String>()

        // 1) Built-in beta packs from assets/stickers/manifest.json
        try {
            val jsonText = context.assets.open("stickers/manifest.json").bufferedReader().use { it.readText() }
            val builtIn = parseManifest(jsonText, isRemote = false)
            for (pack in builtIn) {
                result.add(pack)
                seenPackIds.add(pack.id)
            }
        } catch (_: Exception) {
        }

        // 2) Remotely downloaded packs from filesDir/remote_packs/manifest.json
        val remoteManifest = File(remoteRootDir, "manifest.json")
        if (remoteManifest.exists()) {
            try {
                val jsonText = remoteManifest.readText()
                val remotePacks = parseManifest(jsonText, isRemote = true)
                for (pack in remotePacks) {
                    if (pack.stickers.isNotEmpty()) {
                        if (seenPackIds.contains(pack.id)) {
                            // Replace built-in pack if remote provides updated version with same ID
                            val idx = result.indexOfFirst { it.id == pack.id }
                            if (idx >= 0) result[idx] = pack
                        } else {
                            result.add(pack)
                            seenPackIds.add(pack.id)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return result
    }

    private fun parseManifest(jsonText: String, isRemote: Boolean): List<StickerPack> {
        val root = JSONObject(jsonText)
        val packsJson = root.optJSONArray("packs") ?: JSONArray()
        val packs = mutableListOf<StickerPack>()
        for (i in 0 until packsJson.length()) {
            val pObj = packsJson.getJSONObject(i)
            val packId = pObj.getString("id")
            val title = pObj.getString("title")
            val stickersJson = pObj.optJSONArray("stickers") ?: JSONArray()
            val items = mutableListOf<StickerItem>()
            for (j in 0 until stickersJson.length()) {
                val sObj = stickersJson.getJSONObject(j)
                val sid = sObj.getString("id")
                val label = sObj.optString("label", sid)
                val relFile = sObj.getString("file")
                val mime = sObj.optString("mime", guessMime(relFile))
                val resolvedPath = if (isRemote) {
                    File(remoteRootDir, relFile).absolutePath
                } else {
                    relFile
                }
                if (!isRemote || File(resolvedPath).exists()) {
                    items.add(
                        StickerItem(
                            id = sid,
                            packId = packId,
                            label = label,
                            filePath = resolvedPath,
                            mimeType = mime,
                            isRemote = isRemote
                        )
                    )
                }
            }
            packs.add(StickerPack(id = packId, title = title, isRemote = isRemote, stickers = items))
        }
        return packs
    }

    fun getRecentStickers(allPacks: List<StickerPack>): List<StickerItem> {
        val raw = prefs.getString(KEY_RECENT_LIST, "") ?: ""
        if (raw.isBlank()) return emptyList()
        val byKey = allPacks.flatMap { it.stickers }.associateBy { it.uniqueKey }
        return raw.split(",").mapNotNull { byKey[it] }
    }

    fun recordRecent(item: StickerItem) {
        val raw = prefs.getString(KEY_RECENT_LIST, "") ?: ""
        val list = raw.split(",").filter { it.isNotBlank() && it != item.uniqueKey }.toMutableList()
        list.add(0, item.uniqueKey)
        val trimmed = list.take(24)
        prefs.edit().putString(KEY_RECENT_LIST, trimmed.joinToString(",")).apply()
    }

    /**
     * Copies a sticker into cacheDir/stickers/ so FileProvider can safely serve it to KakaoTalk.
     */
    fun ensureShareableFile(item: StickerItem): File {
        val ext = when {
            item.mimeType.contains("webp") -> "webp"
            item.mimeType.contains("gif") -> "gif"
            else -> "png"
        }
        val packDir = File(shareCacheDir, item.packId)
        if (!packDir.exists()) packDir.mkdirs()
        val outFile = File(packDir, "${item.id}.$ext")

        if (item.isRemote) {
            val src = File(item.filePath)
            if (src.exists() && (!outFile.exists() || outFile.length() != src.length())) {
                src.copyTo(outFile, overwrite = true)
            }
        } else {
            if (!outFile.exists() || outFile.length() == 0L) {
                context.assets.open("stickers/${item.filePath}").use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
        return outFile
    }

    /**
     * Syncs remote sticker packs from a manifest.json URL (e.g., GitHub Raw or GitHub Pages).
     * Must be called on a background thread.
     */
    fun syncRemotePacks(): Pair<Boolean, String> {
        val manifestUrl = getRemoteManifestUrl()
        if (manifestUrl.isBlank()) {
            return Pair(false, "원격 팩 주소가 설정되지 않았습니다. DA 앱에서 주소를 입력해 주세요.")
        }
        return try {
            val manifestText = downloadText(manifestUrl)
            val root = JSONObject(manifestText)
            val packsJson = root.optJSONArray("packs") ?: JSONArray()
            val baseUrl = manifestUrl.substringBeforeLast("/") + "/"
            if (!remoteRootDir.exists()) remoteRootDir.mkdirs()

            var downloadedCount = 0
            for (i in 0 until packsJson.length()) {
                val pObj = packsJson.getJSONObject(i)
                val stickersJson = pObj.optJSONArray("stickers") ?: JSONArray()
                for (j in 0 until stickersJson.length()) {
                    val sObj = stickersJson.getJSONObject(j)
                    val relFile = sObj.getString("file")
                    val targetFile = File(remoteRootDir, relFile)
                    targetFile.parentFile?.mkdirs()
                    if (!targetFile.exists() || targetFile.length() == 0L) {
                        val fileUrl = if (relFile.startsWith("http://") || relFile.startsWith("https://")) {
                            relFile
                        } else {
                            baseUrl + relFile
                        }
                        downloadFile(fileUrl, targetFile)
                        downloadedCount++
                    }
                }
            }
            File(remoteRootDir, "manifest.json").writeText(manifestText)
            val totalPacks = packsJson.length()
            Pair(true, "동기화 완료: 원격 ${totalPacks}개 테마 (신규 ${downloadedCount}장 다운로드)")
        } catch (e: Exception) {
            Pair(false, "동기화 실패: ${e.message ?: "네트워크 오류"}")
        }
    }

    private fun downloadText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(urlStr: String, dest: File) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 15000
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun guessMime(path: String): String {
        return when {
            path.endsWith(".webp", ignoreCase = true) -> "image/webp"
            path.endsWith(".gif", ignoreCase = true) -> "image/gif"
            else -> "image/png"
        }
    }

    companion object {
        private const val KEY_REMOTE_URL = "remote_manifest_url"
        private const val KEY_RECENT_LIST = "recent_stickers"
    }
}
