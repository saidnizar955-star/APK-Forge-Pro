package com.apkforge.pro.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Storage {
    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences("apk_forge_pro", Context.MODE_PRIVATE)

    fun loadSettings(ctx: Context): BuildProfile {
        val p = prefs(ctx)
        return BuildProfile(
            name = p.getString("profile_name", "Default") ?: "Default",
            apktoolPath = p.getString("apktool", "") ?: "",
            zipalignPath = p.getString("zipalign", "") ?: "",
            apksignerPath = p.getString("apksigner", "") ?: "",
            keystorePath = p.getString("keystore", "") ?: "",
            alias = p.getString("alias", "androiddebugkey") ?: "androiddebugkey",
            keyPassword = SecretBox.open(p.getString("keypass", "android") ?: "android")
        )
    }

    fun saveSettings(ctx: Context, profile: BuildProfile) {
        prefs(ctx).edit()
            .putString("profile_name", profile.name)
            .putString("apktool", profile.apktoolPath)
            .putString("zipalign", profile.zipalignPath)
            .putString("apksigner", profile.apksignerPath)
            .putString("keystore", profile.keystorePath)
            .putString("alias", profile.alias)
            .putString("keypass", SecretBox.seal(profile.keyPassword))
            .apply()
    }

    fun loadProfiles(ctx: Context): List<BuildProfile> {
        val raw = prefs(ctx).getString("profiles", null) ?: return listOf(loadSettings(ctx))
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                BuildProfile(
                    name = o.optString("name", "Profile ${i + 1}"),
                    apktoolPath = o.optString("apktool"),
                    zipalignPath = o.optString("zipalign"),
                    apksignerPath = o.optString("apksigner"),
                    keystorePath = o.optString("keystore"),
                    alias = o.optString("alias", "androiddebugkey"),
                    keyPassword = SecretBox.open(o.optString("keypass", "android"))
                )
            }
        } catch (_: Exception) { listOf(loadSettings(ctx)) }
    }

    fun saveProfiles(ctx: Context, profiles: List<BuildProfile>) {
        val arr = JSONArray()
        profiles.forEach { pr ->
            arr.put(JSONObject()
                .put("name", pr.name).put("apktool", pr.apktoolPath)
                .put("zipalign", pr.zipalignPath).put("apksigner", pr.apksignerPath)
                .put("keystore", pr.keystorePath).put("alias", pr.alias)
                .put("keypass", SecretBox.seal(pr.keyPassword)))
        }
        prefs(ctx).edit().putString("profiles", arr.toString()).apply()
    }

    fun recentProjects(ctx: Context): List<String> {
        val raw = prefs(ctx).getString("recent_projects", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        } catch (_: Exception) { emptyList() }
    }

    fun addRecentProject(ctx: Context, path: String) {
        val list = (listOf(path) + recentProjects(ctx).filter { it != path }).take(10)
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs(ctx).edit().putString("recent_projects", arr.toString()).apply()
    }

    fun defaultProjectsDir(ctx: Context): File {
        val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        return File(base, "projects").apply { mkdirs() }
    }

    fun exportReport(ctx: Context, fileName: String, content: String): File {
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "reports").apply { mkdirs() }
        val f = File(dir, fileName)
        f.writeText(content, Charsets.UTF_8)
        return f
    }
}
