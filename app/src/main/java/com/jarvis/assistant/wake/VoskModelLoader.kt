package com.jarvis.assistant.wake

import android.content.Context
import android.content.res.AssetManager
import org.vosk.Model
import java.io.File
import java.io.FileOutputStream

/**
 * Recursively copies assets/model-en-us to filesDir/model-en-us once with a .unpacked_v1 marker,
 * then loads the offline Vosk Model.
 */
object VoskModelLoader {
    private const val ASSET_DIR = "model-en-us"
    private const val MARKER_FILE = ".unpacked_v1"

    fun isBundled(context: Context): Boolean {
        return runCatching {
            val entries = context.assets.list(ASSET_DIR)
            !entries.isNullOrEmpty()
        }.getOrDefault(false)
    }

    fun loadModel(context: Context): Model? {
        val destDir = File(context.filesDir, ASSET_DIR)
        val marker = File(destDir, MARKER_FILE)

        return runCatching {
            if (!marker.exists()) {
                if (destDir.exists()) destDir.deleteRecursively()
                copyAssetDir(context.assets, ASSET_DIR, destDir)
                marker.parentFile?.mkdirs()
                marker.createNewFile()
            }
            Model(destDir.absolutePath)
        }.getOrNull()
    }

    private fun copyAssetDir(assets: AssetManager, assetPath: String, destDir: File) {
        val children = assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            destDir.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { output ->
                    input.copyTo(output)
                }
            }
            return
        }
        if (!destDir.exists()) destDir.mkdirs()
        for (child in children) {
            copyAssetDir(assets, "$assetPath/$child", File(destDir, child))
        }
    }
}
