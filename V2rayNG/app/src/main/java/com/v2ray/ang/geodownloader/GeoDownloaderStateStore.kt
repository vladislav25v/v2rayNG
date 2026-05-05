package com.v2ray.ang.geodownloader

import com.tencent.mmkv.MMKV
import com.v2ray.ang.util.JsonUtil

class GeoDownloaderStateStore {
    private val storage by lazy { MMKV.mmkvWithID(ID_GEO_DOWNLOADER, MMKV.MULTI_PROCESS_MODE) }

    fun getState(defaultSource: String): GeoDownloaderState {
        val json = storage.decodeString(KEY_STATE)
        return JsonUtil.fromJson(json ?: "", GeoDownloaderState::class.java)
            ?: GeoDownloaderState(selectedSource = defaultSource)
    }

    fun saveState(state: GeoDownloaderState) {
        storage.encode(KEY_STATE, JsonUtil.toJson(state))
    }

    fun update(defaultSource: String, transform: (GeoDownloaderState) -> GeoDownloaderState): GeoDownloaderState {
        val updated = transform(getState(defaultSource))
        saveState(updated)
        return updated
    }

    companion object {
        private const val ID_GEO_DOWNLOADER = "GEO_DOWNLOADER"
        private const val KEY_STATE = "state"
    }
}
