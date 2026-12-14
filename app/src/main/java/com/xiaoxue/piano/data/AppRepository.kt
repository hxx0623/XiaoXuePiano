package com.xiaoxue.piano.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.xiaoxue.piano.model.KeyLayoutProfile
import com.xiaoxue.piano.model.PlaybackConfig
import com.xiaoxue.piano.model.SongSheet
import java.io.File

class AppRepository(private val context: Context) {

    private val gson = Gson()
    private val prefs = context.getSharedPreferences("xiaoxue_piano_prefs", Context.MODE_PRIVATE)
    private val songsFile = File(context.filesDir, "songs.json")
    private val profilesFile = File(context.filesDir, "profiles.json")

    fun loadProfiles(): List<KeyLayoutProfile> {
        if (!profilesFile.exists()) {
            val defaults = PresetProfiles.allDefaults()
            saveProfiles(defaults)
            return defaults
        }
        return runCatching {
            val type = object : TypeToken<List<KeyLayoutProfile>>() {}.type
            gson.fromJson<List<KeyLayoutProfile>>(profilesFile.readText(), type)
                ?.takeIf { it.isNotEmpty() } ?: PresetProfiles.allDefaults()
        }.getOrElse { PresetProfiles.allDefaults() }
    }

    fun saveProfiles(profiles: List<KeyLayoutProfile>) {
        profilesFile.writeText(gson.toJson(profiles))
    }

    fun loadSongs(): List<SongSheet> {
        val latestBuiltIns = BuiltInSongs.defaultSongs()
        if (!songsFile.exists()) {
            saveSongs(latestBuiltIns)
            return latestBuiltIns
        }
        val stored = runCatching {
            val type = object : TypeToken<List<SongSheet>>() {}.type
            gson.fromJson<List<SongSheet>>(songsFile.readText(), type) ?: emptyList()
        }.getOrElse { emptyList() }

        // 保留用户自己导入的曲子，自动刷新/合并新版内置多声部曲库
        val userImported = stored.filter { it.format != com.xiaoxue.piano.model.SheetFormat.BUILT_IN }
        val merged = userImported + latestBuiltIns
        saveSongs(merged)
        return merged
    }

    fun saveSongs(songs: List<SongSheet>) {
        songsFile.writeText(gson.toJson(songs))
    }

    fun loadConfig(): PlaybackConfig {
        val raw = prefs.getString("playback_config", null) ?: return PlaybackConfig()
        return runCatching { gson.fromJson(raw, PlaybackConfig::class.java) }
            .getOrElse { PlaybackConfig() }
    }

    fun saveConfig(config: PlaybackConfig) {
        prefs.edit().putString("playback_config", gson.toJson(config)).apply()
    }

    fun loadActiveProfileId(): String {
        return prefs.getString("active_profile_id", "preset_dst_newhome_22")
            ?: "preset_dst_newhome_22"
    }

    fun saveActiveProfileId(profileId: String) {
        prefs.edit().putString("active_profile_id", profileId).apply()
    }
}
