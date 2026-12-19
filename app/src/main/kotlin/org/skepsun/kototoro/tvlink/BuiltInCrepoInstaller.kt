package org.skepsun.kototoro.tvlink

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.skepsun.kototoro.cloudstream.runtime.CloudstreamRuntimeManager
import org.skepsun.kototoro.extensions.install.ExtensionInstallMode
import org.skepsun.kototoro.extensions.install.ExtensionInstallService
import org.skepsun.kototoro.extensions.repo.ExternalExtensionRepoRepository
import org.skepsun.kototoro.extensions.repo.ExternalExtensionType
import org.skepsun.kototoro.extensions.repo.RepoAvailableExtension
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Ensures the built-in `saimon-9898/crepo` CloudStream extension repository is:
 * 1. Installed offline immediately if `.cs3` files were pre-bundled into `assets/crepo/`
 *    by the TV APK GitHub Actions workflow.
 * 2. Registered in Yokai's [ExternalExtensionRepoRepository] so updates and additional
 *    plugins can be browsed and installed directly from the TV Home screen.
 */
@Singleton
class BuiltInCrepoInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repoRepository: ExternalExtensionRepoRepository,
    private val installService: ExtensionInstallService,
    private val cloudstreamRuntimeManager: CloudstreamRuntimeManager,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun ensureBundledAndRegistered(): CrepoBootstrapResult = withContext(Dispatchers.IO) {
        val bundledInstalled = installBundledAssetsIfPresent()
        val registered = ensureRepoRegistered()
        val available = if (registered) {
            runCatching {
                repoRepository.getAvailableExtensions(ExternalExtensionType.CLOUDSTREAM)
                    .filter { it.repoUrl.contains(REPO_KEY, ignoreCase = true) || it.repoName.contains("crepo", ignoreCase = true) }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        CrepoBootstrapResult(
            repoRegistered = registered,
            bundledInstalledCount = bundledInstalled,
            availableExtensions = available,
        )
    }

    suspend fun refreshAvailableExtensions(): List<RepoAvailableExtension> = withContext(Dispatchers.IO) {
        ensureRepoRegistered()
        runCatching {
            repoRepository.getAvailableExtensions(ExternalExtensionType.CLOUDSTREAM)
                .filter { it.repoUrl.contains(REPO_KEY, ignoreCase = true) || it.repoName.contains("crepo", ignoreCase = true) }
        }.getOrDefault(emptyList())
    }

    suspend fun installExtension(ext: RepoAvailableExtension): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            installService.install(ext, ExtensionInstallMode.LOCAL_APK)
            Unit
        }
    }

    /**
     * Installs any `.cs3` archives baked into `app/src/main/assets/crepo/` at build time.
     * Safe to call on every launch; already-installed archive names are skipped unless changed.
     */
    private fun installBundledAssetsIfPresent(): Int {
        val assetFiles = runCatching {
            context.assets.list(ASSETS_DIR)?.filter { it.endsWith(".cs3", ignoreCase = true) }.orEmpty()
        }.getOrDefault(emptyList())
        if (assetFiles.isEmpty()) return 0

        val outDir = File(context.cacheDir, "crepo-bundled").apply { mkdirs() }
        val pluginPrefs = context.getSharedPreferences("cloudstream_plugin_versions", Context.MODE_PRIVATE)
        var installedCount = 0

        for (fileName in assetFiles) {
            val markerKey = "bundled_$fileName"
            if (prefs.getBoolean(markerKey, false)) continue
            val tempFile = File(outDir, fileName)
            val copied = runCatching {
                context.assets.open("$ASSETS_DIR/$fileName").use { input ->
                    tempFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }.isSuccess
            if (!copied) continue

            val pkgName = "crepo.${fileName.removeSuffix(".cs3").lowercase().replace(Regex("[^a-z0-9._-]"), "_")}"
            val installed = runCatching {
                cloudstreamRuntimeManager.installPlugin(tempFile, fileName, pkgName)
                pluginPrefs.edit()
                    .putLong(pkgName, 1L)
                    .putString("$pkgName:name", fileName.removeSuffix(".cs3"))
                    .putString("$pkgName:repo", REPO_WEB_URL)
                    .putString("$pkgName:repoName", "crepo (Built-in)")
                    .putString("$pkgName:archive", fileName)
                    .apply()
                prefs.edit().putBoolean(markerKey, true).apply()
                installedCount++
            }.onFailure { err ->
                Log.w(TAG, "Failed to install bundled crepo plugin $fileName: ${err.message}")
            }.isSuccess
            tempFile.delete()
            if (!installed) {
                Log.w(TAG, "Skipping bundled crepo plugin $fileName")
            }
        }
        return installedCount
    }

    private suspend fun ensureRepoRegistered(): Boolean {
        val existing = runCatching {
            repoRepository.getByType(ExternalExtensionType.CLOUDSTREAM)
        }.getOrDefault(emptyList())
        if (existing.any { it.baseUrl.contains(REPO_KEY, ignoreCase = true) || it.website.contains(REPO_KEY, ignoreCase = true) }) {
            return true
        }
        for (candidate in CANDIDATE_URLS) {
            val result = runCatching {
                repoRepository.addRepo(ExternalExtensionType.CLOUDSTREAM, candidate)
            }.getOrNull()
            if (result is ExternalExtensionRepoRepository.AddRepoResult.Success ||
                result is ExternalExtensionRepoRepository.AddRepoResult.RepoAlreadyExists ||
                result is ExternalExtensionRepoRepository.AddRepoResult.DuplicateFingerprint
            ) {
                prefs.edit().putString(KEY_RESOLVED_REPO_URL, candidate).apply()
                return true
            }
        }
        return false
    }

    data class CrepoBootstrapResult(
        val repoRegistered: Boolean,
        val bundledInstalledCount: Int,
        val availableExtensions: List<RepoAvailableExtension>,
    )

    companion object {
        private const val TAG = "BuiltInCrepo"
        private const val PREFS_NAME = "kototoro_tvlink_crepo"
        private const val KEY_RESOLVED_REPO_URL = "resolved_repo_url"
        const val ASSETS_DIR = "crepo"
        const val REPO_KEY = "saimon-9898/crepo"
        const val REPO_WEB_URL = "https://github.com/saimon-9898/crepo"

        val CANDIDATE_URLS = listOf(
            "https://raw.githubusercontent.com/saimon-9898/crepo/builds/repo.json",
            "https://raw.githubusercontent.com/saimon-9898/crepo/builds/plugins.json",
            "https://raw.githubusercontent.com/saimon-9898/crepo/main/repo.json",
            "https://raw.githubusercontent.com/saimon-9898/crepo/master/repo.json",
            "https://raw.githubusercontent.com/saimon-9898/crepo/main/plugins.json",
            REPO_WEB_URL,
        )
    }
}
