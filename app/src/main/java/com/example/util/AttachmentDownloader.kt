package com.example.util

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.AccountEntity
import com.example.data.AttachmentItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Downloads IMAP attachment parts on demand into an app-private cache directory confined strictly
 * to `cacheDir/attachments/` and exposes read-only FileProvider URIs for safe viewing or SAF saving.
 */
object AttachmentDownloader {

    suspend fun downloadToCacheAndGetUri(
        context: Context,
        account: AccountEntity,
        auth: ImapAuth,
        logicalFolder: String,
        serverUid: Long,
        attachment: AttachmentItem
    ): Result<Pair<File, Uri>> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = RealImapClient.fetchAttachmentBytes(
                rawHost = account.imapHost,
                port = account.imapPort,
                email = account.email,
                auth = auth,
                logicalFolder = logicalFolder,
                uid = serverUid,
                partId = attachment.partId,
                encoding = attachment.encoding
            ).getOrThrow()

            val baseDir = File(context.cacheDir, "attachments").apply { mkdirs() }
            val safeName = sanitizeLocalFilename("${serverUid}_${attachment.partId}_${attachment.name}")
            val targetFile = File(baseDir, safeName)

            val canonicalBase = baseDir.canonicalPath
            val canonicalTarget = targetFile.canonicalPath
            if (!canonicalTarget.startsWith(canonicalBase + File.separator)) {
                throw SecurityException("Invalid attachment path.")
            }

            FileOutputStream(targetFile).use { it.write(bytes) }
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, targetFile)
            targetFile to uri
        }
    }

    suspend fun copyUriToDestination(
        context: Context,
        sourceUri: Uri,
        destinationUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            resolver.openInputStream(sourceUri)?.use { input ->
                resolver.openOutputStream(destinationUri)?.use { output ->
                    input.copyTo(output)
                } ?: throw IllegalStateException("Could not open destination stream.")
            } ?: throw IllegalStateException("Could not open source attachment stream.")
            Unit
        }
    }

    internal fun sanitizeLocalFilename(raw: String): String {
        val cleaned = raw
            .replace("/", "_")
            .replace("\\", "_")
            .replace("..", "_")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_', '.')
            .take(120)
        return cleaned.ifBlank { "attachment.bin" }
    }
}
