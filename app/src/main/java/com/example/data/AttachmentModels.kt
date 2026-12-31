package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class AttachmentItem(
    val name: String,
    val uriString: String,
    val sizeBytes: Long = 0L,
    val mimeType: String = "application/octet-stream",
    val partId: String = "",
    val encoding: String = "",
    val contentId: String = "",
    val isInline: Boolean = false
) {
    fun formattedSize(context: Context): String =
        formattedSize(context.getString(R.string.attachment_unknown_size))

    fun formattedSize(unknownSizeLabel: String): String {
        if (sizeBytes <= 0L) return unknownSizeLabel
        val kb = sizeBytes / 1024.0
        val locale = Locale.getDefault()
        if (kb < 1024.0) return String.format(locale, "%.1f KB", kb)
        return String.format(locale, "%.1f MB", kb / 1024.0)
    }

    companion object {
        fun encodeList(items: List<AttachmentItem>): String? {
            if (items.isEmpty()) return null
            val array = JSONArray()
            items.forEach { item ->
                array.put(
                    JSONObject().apply {
                        put("name", item.name)
                        put("uri", item.uriString)
                        put("size", item.sizeBytes)
                        put("mime", item.mimeType)
                        if (item.partId.isNotBlank()) put("partId", item.partId)
                        if (item.encoding.isNotBlank()) put("encoding", item.encoding)
                        if (item.contentId.isNotBlank()) put("cid", item.contentId)
                        if (item.isInline) put("inline", true)
                    }
                )
            }
            return array.toString()
        }

        fun decodeList(raw: String?, defaultName: String = "Attachment"): List<AttachmentItem> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(raw)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        add(
                            AttachmentItem(
                                name = obj.optString("name", defaultName),
                                uriString = obj.optString("uri", ""),
                                sizeBytes = obj.optLong("size", 0L),
                                mimeType = obj.optString("mime", "application/octet-stream"),
                                partId = obj.optString("partId", ""),
                                encoding = obj.optString("encoding", ""),
                                contentId = obj.optString("cid", ""),
                                isInline = obj.optBoolean("inline", false)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                listOf(AttachmentItem(name = raw, uriString = ""))
            }
        }

        fun fromUri(context: Context, uri: Uri): AttachmentItem {
            val resolver = context.contentResolver
            var name = uri.lastPathSegment ?: context.getString(R.string.attachment_default_name)
            var size = 0L
            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                        }
                    }
            }
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            return AttachmentItem(
                name = name,
                uriString = uri.toString(),
                sizeBytes = size,
                mimeType = mime
            )
        }
    }
}
