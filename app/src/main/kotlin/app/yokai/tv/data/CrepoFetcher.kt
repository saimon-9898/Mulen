package app.yokai.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Fetches real CloudStream repository metadata (repo.json / plugins.json) from
 * `https://github.com/saimon-9898/crepo` (or a user-configured repo URL).
 */
object CrepoFetcher {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchRepo(inputUrl: String): CrepoStatus = withContext(Dispatchers.IO) {
        val candidates = buildCandidateUrls(inputUrl)
        var lastError: String? = null

        for (candidate in candidates) {
            try {
                val body = httpGet(candidate) ?: continue
                val trimmed = body.trim()
                if (trimmed.startsWith("[")) {
                    val plugins = parsePluginArray(trimmed, "crepo")
                    return@withContext CrepoStatus(
                        isLoading = false,
                        resolvedUrl = candidate,
                        repoName = deriveName(candidate),
                        plugins = plugins,
                        error = null,
                    )
                } else if (trimmed.startsWith("{")) {
                    val obj = json.parseToJsonElement(trimmed).jsonObject
                    val repoName = obj["name"]?.jsonPrimitive?.contentOrNull?.ifBlank { deriveName(candidate) }
                        ?: deriveName(candidate)
                    val pluginLists = obj["pluginLists"]?.jsonArray?.mapNotNull {
                        it.jsonPrimitive.contentOrNull
                    }.orEmpty()
                    val allPlugins = mutableListOf<CrepoPluginItem>()
                    for (listUrl in pluginLists) {
                        val resolvedListUrl = resolveRelativeUrl(candidate, listUrl)
                        val listBody = httpGet(resolvedListUrl) ?: continue
                        allPlugins += parsePluginArray(listBody, repoName)
                    }
                    if (allPlugins.isEmpty()) {
                        val fallbackUrl = resolveRelativeUrl(candidate, "plugins.json")
                        httpGet(fallbackUrl)?.let { allPlugins += parsePluginArray(it, repoName) }
                    }
                    return@withContext CrepoStatus(
                        isLoading = false,
                        resolvedUrl = candidate,
                        repoName = repoName,
                        plugins = allPlugins,
                        error = null,
                    )
                }
            } catch (e: Exception) {
                lastError = e.message
            }
        }

        CrepoStatus(
            isLoading = false,
            resolvedUrl = null,
            repoName = "saimon-9898/crepo",
            plugins = emptyList(),
            error = lastError ?: "Could not reach repo.json/plugins.json (repository may be private or empty).",
        )
    }

    private fun buildCandidateUrls(raw: String): List<String> {
        val cleaned = raw.trim().trimEnd('/')
        if (cleaned.endsWith(".json", ignoreCase = true)) return listOf(cleaned)
        val ghMatch = Regex("""https?://github\.com/([^/]+)/([^/]+)""").find(cleaned)
        if (ghMatch != null) {
            val owner = ghMatch.groupValues[1]
            val repo = ghMatch.groupValues[2].removeSuffix(".git")
            return listOf(
                "https://raw.githubusercontent.com/$owner/$repo/main/repo.json",
                "https://raw.githubusercontent.com/$owner/$repo/master/repo.json",
                "https://raw.githubusercontent.com/$owner/$repo/builds/repo.json",
                "https://raw.githubusercontent.com/$owner/$repo/main/plugins.json",
                "https://raw.githubusercontent.com/$owner/$repo/master/plugins.json",
                "https://raw.githubusercontent.com/$owner/$repo/builds/plugins.json",
            )
        }
        return listOf("$cleaned/repo.json", "$cleaned/plugins.json")
    }

    private fun resolveRelativeUrl(baseUrl: String, target: String): String {
        if (target.startsWith("http://") || target.startsWith("https://")) return target
        val parent = baseUrl.substringBeforeLast('/')
        return "$parent/${target.trimStart('/')}"
    }

    private fun parsePluginArray(raw: String, repoName: String): List<CrepoPluginItem> {
        val array: JsonArray = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj: JsonObject = elem as? JsonObject ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            CrepoPluginItem(
                name = name,
                internalName = obj["internalName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                url = obj["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                version = obj["version"]?.jsonPrimitive?.longOrNull ?: 0L,
                description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                language = obj["language"]?.jsonPrimitive?.contentOrNull ?: "all",
                repoName = repoName,
            )
        }
    }

    private fun httpGet(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 8000
            setRequestProperty("User-Agent", "YokaiTV/1.0")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun deriveName(url: String): String {
        val parts = url.split("/").filter { it.isNotBlank() }
        return if (parts.size >= 4) "${parts[2]}/${parts[3]}" else "crepo"
    }
}
