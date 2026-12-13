package com.beamlink.peer.send

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Saved send so a paused or waiting job can restart from the receiver offset.
 */
data class SendJob(
    val uris: ArrayList<String>,
    val names: ArrayList<String>,
    val sizes: LongArray,
    val targetIp: String,
    val targetPort: Int,
    val targetDeviceId: String,
    val tlsFingerprint: String?,
    val tlsPort: Int?,
    var fileIndex: Int = 0,
    var transferId: UUID? = null,
) {

    /**
     * JSON text that fromJson reads back.
     */
    fun toJson(): String {
        return JSONObject()
            .put("uris", JSONArray(uris))
            .put("names", JSONArray(names))
            .put("sizes", JSONArray(sizes.toList()))
            .put("targetIp", targetIp)
            .put("targetPort", targetPort)
            .put("targetDeviceId", targetDeviceId)
            .put("tlsFingerprint", tlsFingerprint ?: JSONObject.NULL)
            .put("tlsPort", tlsPort ?: JSONObject.NULL)
            .put("fileIndex", fileIndex)
            .put("transferId", transferId?.toString() ?: JSONObject.NULL)
            .toString()
    }

    companion object {

        /**
         * Reads a job saved by toJson. Bad text gives null.
         */
        fun fromJson(text: String): SendJob? {
            return try {
                val json = JSONObject(text)
                SendJob(
                    uris = strings(json.getJSONArray("uris")),
                    names = strings(json.getJSONArray("names")),
                    sizes = longs(json.getJSONArray("sizes")),
                    targetIp = json.getString("targetIp"),
                    targetPort = json.getInt("targetPort"),
                    targetDeviceId = json.getString("targetDeviceId"),
                    tlsFingerprint = optionalString(json, "tlsFingerprint"),
                    tlsPort = optionalString(json, "tlsPort")?.toIntOrNull(),
                    fileIndex = json.getInt("fileIndex"),
                    transferId = optionalString(json, "transferId")?.let(UUID::fromString),
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun optionalString(json: JSONObject, key: String): String? {
            return if (json.isNull(key)) null else json.get(key).toString()
        }

        private fun strings(array: JSONArray): ArrayList<String> {
            val out = ArrayList<String>()
            for (i in 0 until array.length()) {
                out.add(array.getString(i))
            }
            return out
        }

        private fun longs(array: JSONArray): LongArray {
            return LongArray(array.length()) { array.getLong(it) }
        }
    }
}
