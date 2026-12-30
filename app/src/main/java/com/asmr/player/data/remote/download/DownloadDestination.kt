package com.asmr.player.data.remote.download

import com.asmr.player.i18n.appString
import com.asmr.player.R
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.edit
import com.asmr.player.data.settings.SettingsKeys
import com.asmr.player.data.settings.settingsDataStore
import com.asmr.player.nas.ActiveWebDav
import com.asmr.player.nas.DavEntry
import com.asmr.player.nas.WebDavClient
import com.asmr.player.nas.LibraryWorkspace
import com.asmr.player.util.documentTreeDisplayPath
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

sealed interface DownloadDestination {
    val root: String
    val label: String
    val displayPath: String

    data class Default(
        override val root: String,
        override val label: String = appString(R.string.ui_default_directory_application_specific),
        override val displayPath: String = root,
    ) : DownloadDestination

    data class DocumentTree(
        override val root: String,
        override val label: String,
        override val displayPath: String = root,
    ) : DownloadDestination
}

data class DownloadStorageEntry(
    val reference: String,
    val relativePath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val modified: Long = 0,
)

@Singleton
class DownloadDestinationStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val destination: Flow<DownloadDestination> = context.settingsDataStore.data.map { preferences ->
        LibraryWorkspace.location?.let { location ->
            return@map DownloadDestination.DocumentTree(
                LibraryWorkspace.tree(LibraryWorkspace.DOWNLOADS).toString(), "WebDAV",
                location.url(LibraryWorkspace.DOWNLOADS).toString(),
            )
        }
        val treeUri = preferences[SettingsKeys.DOWNLOAD_DIRECTORY_TREE_URI].orEmpty().trim()
        if (treeUri.isBlank()) {
            defaultDestination()
        } else {
            DownloadDestination.DocumentTree(
                root = treeUri,
                label = preferences[SettingsKeys.DOWNLOAD_DIRECTORY_LABEL]
                    .orEmpty()
                    .ifBlank { appString(R.string.ui_custom_directory) },
                displayPath = documentTreeDisplayPath(context, treeUri),
            )
        }
    }

    fun defaultDestination(): DownloadDestination.Default = DownloadDestination.Default(
        root = File(context.getExternalFilesDir(null), LibraryWorkspace.name("albums")).absolutePath,
    )

    suspend fun current(): DownloadDestination = destination.first()

    suspend fun set(destination: DownloadDestination) {
        context.settingsDataStore.edit { preferences ->
            when (destination) {
                is DownloadDestination.Default -> {
                    preferences.remove(SettingsKeys.DOWNLOAD_DIRECTORY_TREE_URI)
                    preferences.remove(SettingsKeys.DOWNLOAD_DIRECTORY_LABEL)
                }

                is DownloadDestination.DocumentTree -> {
                    preferences[SettingsKeys.DOWNLOAD_DIRECTORY_TREE_URI] = destination.root
                    preferences[SettingsKeys.DOWNLOAD_DIRECTORY_LABEL] = destination.label
                }
            }
        }
    }
}

@Singleton
class DownloadStorageGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val resolver: ContentResolver
        get() = context.contentResolver

    fun isDocumentReference(reference: String): Boolean = reference.startsWith("content://")

    fun hasPersistedWritePermission(treeUri: String): Boolean {
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return false
        if (LibraryWorkspace.owns(uri)) return LibraryWorkspace.nas
        return resolver.persistedUriPermissions.any { permission ->
            permission.uri == uri && permission.isReadPermission && permission.isWritePermission
        }
    }

    fun displayName(uri: Uri): String {
        val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return runCatching {
            resolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use ""
                val index = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (index >= 0) cursor.getString(index).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("").ifBlank { uri.lastPathSegment.orEmpty().ifBlank { appString(R.string.ui_custom_directory) } }
    }

    suspend fun resolveDirectory(root: String, relativePath: String): String = withContext(Dispatchers.IO) {
        val segments = relativePath.replace('\\', '/').split('/').filter { it.isNotBlank() }
        require(segments.none { it == "." || it == ".." }) { appString(R.string.ui_download_relative_path_is_invalid) }
        if (!isDocumentReference(root)) {
            var current = File(root)
            segments.forEach { segment -> current = File(current, segment) }
            check(current.exists() || current.mkdirs()) { appString(R.string.ui_unable_to_create_download_directory) }
            return@withContext current.absolutePath
        }

        if (LibraryWorkspace.nas && root == LibraryWorkspace.tree(LibraryWorkspace.DOWNLOADS).toString()) {
            ActiveWebDav.client(context).ensureDownloadDirectory()
        }
        var current = normalizeDocumentReference(root)
        segments.forEach { segment ->
            current = findChild(current, segment, directoryOnly = true)
                ?: DocumentsContract.createDocument(
                    resolver,
                    Uri.parse(current),
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    segment,
                )?.toString()
                ?: error(appString(R.string.ui_unable_to_create_download_directory))
        }
        current
    }

    internal fun batchFolders(
        root: String,
        requested: Map<String, Set<String>> = emptyMap(),
        exactFolder: String? = null,
    ) = DownloadBatchFolders(root, requested, exactFolder)

    internal data class ExistingFile(val reference: String, val size: Long)

    internal inner class DownloadBatchFolders(
        private val root: String,
        private val requested: Map<String, Set<String>>,
        private val exactFolder: String?,
    ) {
        private val nas = LibraryWorkspace.owns(Uri.parse(root))
        private val resolved = mutableMapOf<String, String>()
        private val listings = mutableMapOf<String, Map<String, ExistingFile>>()

        suspend fun resolve(relativePath: String): String {
            resolved[relativePath]?.let { return it }
            val reference = when {
                nas -> resolveNas(relativePath)
                !isDocumentReference(root) -> File(root, relativePath).absolutePath
                relativePath.isEmpty() -> normalizeDocumentReference(root)
                else -> {
                    val parent = resolve(relativePath.substringBeforeLast('/', ""))
                    resolveDirectory(parent, relativePath.substringAfterLast('/'))
                }
            }
            return reference.also { resolved[relativePath] = it }
        }

        private suspend fun resolveNas(relativePath: String): String {
            val directory = if (relativePath.isEmpty()) normalizeDocumentReference(root)
                else nasBatchChildReference(root, relativePath)
            val client = ActiveWebDav.client(context)
            val path = LibraryWorkspace.path(Uri.parse(directory))
            val names = requested[relativePath].orEmpty()
            var files = lookupNasFolder(client, path, names, relativePath == exactFolder)
            if (files == null) {
                if (relativePath.isNotEmpty()) resolve(relativePath.substringBeforeLast('/', ""))
                files = if (client.createDownloadDirectory(path)) {
                    emptyList()
                } else {
                    checkNotNull(lookupNasFolder(client, path, names, relativePath == exactFolder))
                }
            }
            listings[directory] = files.associate { entry ->
                entry.name to ExistingFile(nasChildReference(directory, entry.name), entry.size)
            }
            return directory
        }

        private suspend fun lookupNasFolder(
            client: WebDavClient,
            path: String,
            names: Set<String>,
            exact: Boolean,
        ): List<DavEntry>? {
            if (names.size > 1 && !exact) return client.downloadFiles(path, names)
            val found = when (names.size) {
                0 -> emptyList()
                1 -> listOfNotNull(client.downloadFile("$path/${names.single()}"))
                else -> coroutineScope {
                    names.map { name -> async { client.downloadFile("$path/$name") } }.awaitAll().filterNotNull()
                }
            }
            // A successful file probe already proves that the folder exists.
            return if (found.isNotEmpty() || client.downloadDirectoryExists(path)) found else null
        }

        fun existingFiles(directory: String, names: Set<String>): Map<String, ExistingFile> {
            if (nas) return listings[directory].orEmpty()
            if (names.isEmpty()) return emptyMap()
            if (isDocumentReference(directory)) {
                return queryChildren(directory).filter { !it.isDirectory && it.displayName in names }
                    .associate { it.displayName to ExistingFile(it.reference, it.sizeBytes) }
            }
            return names.mapNotNull { name ->
                val file = File(directory, name)
                if (file.isFile) name to ExistingFile(file.absolutePath, file.length()) else null
            }.toMap()
        }
    }

    internal fun nasBatchChildReference(root: String, relativePath: String): String =
        nasChildReference(normalizeDocumentReference(root), relativePath)

    internal suspend fun walkNasDownload(root: String): List<DownloadStorageEntry> {
        val uri = Uri.parse(normalizeDocumentReference(root))
        val path = LibraryWorkspace.path(uri)
        val prefix = if (path.isEmpty()) "" else "$path/"
        return ActiveWebDav.client(context).downloadTree(path).map { entry ->
            entry.toDownloadStorageEntry(uri).copy(relativePath = entry.path.removePrefix(prefix))
        }
    }

    internal fun markNasDownloadComplete(root: String) {
        val marker = nasBatchChildReference(root, ".download_complete")
        ActiveWebDav.client(context).createFile(LibraryWorkspace.path(Uri.parse(marker)))
    }

    internal suspend fun deleteNasDownloadDirectory(reference: String) {
        ActiveWebDav.client(context).deleteDownloadDirectory(LibraryWorkspace.path(Uri.parse(reference)))
    }

    internal fun nasChildReference(directory: String, name: String): String {
        val uri = Uri.parse(directory)
        val path = "${LibraryWorkspace.path(uri)}/$name"
        return DocumentsContract.buildDocumentUriUsingTree(uri, LibraryWorkspace.documentId(path)).toString()
    }

    suspend fun findFile(directory: String, name: String): String? = withContext(Dispatchers.IO) {
        require(name.isNotBlank() && '/' !in name && '\\' !in name) { appString(R.string.ui_download_file_name_is_invalid) }
        if (!isDocumentReference(directory)) {
            return@withContext File(directory, name).takeIf { it.isFile }?.absolutePath
        }
        findChild(directory, name, directoryOnly = false)
    }

    suspend fun ensureFile(directory: String, name: String, mimeType: String): String = withContext(Dispatchers.IO) {
        require(name.isNotBlank() && '/' !in name && '\\' !in name) { appString(R.string.ui_download_file_name_is_invalid) }
        if (!isDocumentReference(directory)) {
            val file = File(directory, name)
            file.parentFile?.mkdirs()
            return@withContext file.absolutePath
        }
        findChild(directory, name, directoryOnly = false)?.let { return@withContext it }
        val created = DocumentsContract.createDocument(
            resolver,
            Uri.parse(directory),
            mimeType,
            name,
        ) ?: error(appString(R.string.ui_unable_to_create_file_in_download_directory))
        val exactDocument = if (displayName(created) == name) {
            created
        } else {
            runCatching { DocumentsContract.renameDocument(resolver, created, name) }
                .getOrNull()
                ?: created
        }
        if (displayName(exactDocument) != name) {
            runCatching { DocumentsContract.deleteDocument(resolver, exactDocument) }
            error(appString(R.string.ui_the_document_provider_changed_the_download_file_name))
        }
        exactDocument.toString()
    }

    fun exists(reference: String): Boolean {
        if (reference.isBlank()) return false
        if (!isDocumentReference(reference)) return File(reference).exists()
        return runCatching {
            resolver.query(
                Uri.parse(reference),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }

    internal fun nasFileSize(reference: String): Long? = try {
        ActiveWebDav.client(context).stat(LibraryWorkspace.path(Uri.parse(reference))).takeUnless { it.directory }?.size
    } catch (error: com.asmr.player.nas.WebDavHttpException) {
        if (error.status != 404) throw error
        null
    }

    fun size(reference: String): Long {
        if (reference.isBlank()) return 0L
        if (!isDocumentReference(reference)) return File(reference).length().coerceAtLeast(0L)
        return runCatching {
            resolver.query(
                Uri.parse(reference),
                arrayOf(DocumentsContract.Document.COLUMN_SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use 0L
                val index = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else 0L
            } ?: 0L
        }.getOrDefault(0L).coerceAtLeast(0L)
    }

    fun openInput(reference: String): InputStream {
        return if (isDocumentReference(reference)) {
            resolver.openInputStream(Uri.parse(reference)) ?: error(appString(R.string.ui_unable_to_read_downloaded_file))
        } else {
            File(reference).inputStream()
        }
    }

    internal suspend fun matchesNasDownload(reference: String, openLocal: () -> InputStream): Boolean =
        ActiveWebDav.client(context).matchesContent(LibraryWorkspace.path(Uri.parse(reference)), openLocal)

    suspend fun write(reference: String, size: Long = -1L, writer: (OutputStream) -> Unit) {
        val uri = Uri.parse(reference)
        if (LibraryWorkspace.owns(uri)) {
            ActiveWebDav.client(context).put(LibraryWorkspace.path(uri), object : okhttp3.RequestBody() {
                override fun contentType() = null
                override fun contentLength() = size
                override fun isOneShot() = true
                override fun writeTo(sink: okio.BufferedSink) = writer(sink.outputStream())
            })
            return
        }
        val output = if (isDocumentReference(reference)) {
            resolver.openOutputStream(Uri.parse(reference), "wt") ?: error(appString(R.string.ui_unable_to_write_download_file))
        } else {
            File(reference).outputStream()
        }
        output.use(writer)
    }

    fun walk(root: String): List<DownloadStorageEntry> {
        if (!isDocumentReference(root)) {
            val rootFile = File(root)
            if (!rootFile.isDirectory) return emptyList()
            return rootFile.walkTopDown().drop(1).map { file ->
                DownloadStorageEntry(
                    reference = file.absolutePath,
                    relativePath = file.relativeTo(rootFile).path.replace('\\', '/'),
                    displayName = file.name,
                    mimeType = if (file.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "",
                    sizeBytes = if (file.isFile) file.length().coerceAtLeast(0L) else 0L,
                    isDirectory = file.isDirectory,
                )
            }.toList()
        }

        val out = mutableListOf<DownloadStorageEntry>()
        fun visit(parentReference: String, parentRelativePath: String) {
            queryChildren(parentReference).forEach { entry ->
                val relativePath = if (parentRelativePath.isBlank()) {
                    entry.displayName
                } else {
                    "$parentRelativePath/${entry.displayName}"
                }
                val resolved = entry.copy(relativePath = relativePath)
                out += resolved
                if (resolved.isDirectory) visit(resolved.reference, relativePath)
            }
        }
        visit(normalizeDocumentReference(root), "")
        return out
    }

    fun delete(reference: String): Boolean {
        if (reference.isBlank()) return false
        return if (isDocumentReference(reference)) {
            runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(reference)) }.getOrDefault(false)
        } else {
            val file = File(reference)
            if (file.isDirectory) file.deleteRecursively() else file.delete()
        }
    }

    fun isSameOrDescendant(reference: String, root: String): Boolean {
        if (reference.isBlank() || root.isBlank()) return false
        if (!isDocumentReference(reference) && !isDocumentReference(root)) {
            val candidate = runCatching { File(reference).canonicalFile }.getOrNull() ?: return false
            val ancestor = runCatching { File(root).canonicalFile }.getOrNull() ?: return false
            return candidate == ancestor || candidate.path.startsWith(ancestor.path.trimEnd(File.separatorChar) + File.separator)
        }
        if (!isDocumentReference(reference) || !isDocumentReference(root)) return false
        val candidate = documentIdentity(reference) ?: return false
        val ancestor = documentIdentity(root) ?: return false
        if (candidate.first != ancestor.first) return false
        return candidate.second == ancestor.second || candidate.second.startsWith(ancestor.second.trimEnd('/') + "/")
    }

    fun stableIdentity(reference: String): String {
        if (!isDocumentReference(reference)) {
            return runCatching { File(reference).canonicalPath }.getOrDefault(File(reference).absolutePath)
        }
        val identity = documentIdentity(reference) ?: return reference
        return "${identity.first}:${identity.second}"
    }

    private fun normalizeDocumentReference(reference: String): String {
        val uri = Uri.parse(reference)
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty().ifBlank { treeId }
        return if (treeId.isNotBlank() && documentId.isNotBlank()) {
            DocumentsContract.buildDocumentUriUsingTree(uri, documentId).toString()
        } else {
            reference
        }
    }

    private fun findChild(parentReference: String, name: String, directoryOnly: Boolean): String? {
        return queryChildren(parentReference).firstOrNull { entry ->
            entry.displayName == name && (!directoryOnly || entry.isDirectory)
        }?.reference
    }

    private fun queryChildren(parentReference: String): List<DownloadStorageEntry> {
        val parentUri = Uri.parse(parentReference)
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(parentUri) }.getOrNull().orEmpty()
        val parentId = runCatching { DocumentsContract.getDocumentId(parentUri) }.getOrNull().orEmpty().ifBlank { treeId }
        if (parentId.isBlank()) return emptyList()
        val treeUri = if (treeId.isNotBlank()) {
            DocumentsContract.buildTreeDocumentUri(parentUri.authority, treeId)
        } else {
            parentUri
        }
        if (LibraryWorkspace.owns(parentUri)) {
            return ActiveWebDav.client(context).list(LibraryWorkspace.path(parentId)).map { it.toDownloadStorageEntry(treeUri) }
        }
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        return resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val result = mutableListOf<DownloadStorageEntry>()
            while (cursor.moveToNext()) {
                val childName = cursor.getString(nameIndex).orEmpty()
                val mime = cursor.getString(mimeIndex).orEmpty()
                result += DownloadStorageEntry(
                    reference = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idIndex)).toString(),
                    relativePath = childName,
                    displayName = childName,
                    mimeType = mime,
                    sizeBytes = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else 0L,
                    isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                )
            }
            result
        }.orEmpty()
    }

    private fun DavEntry.toDownloadStorageEntry(tree: Uri) = DownloadStorageEntry(
        reference = DocumentsContract.buildDocumentUriUsingTree(tree, LibraryWorkspace.documentId(path)).toString(),
        relativePath = name,
        displayName = name,
        mimeType = if (directory) DocumentsContract.Document.MIME_TYPE_DIR else downloadMimeType(name),
        sizeBytes = size,
        isDirectory = directory,
        modified = modified,
    )

    private fun documentIdentity(reference: String): Pair<String, String>? {
        val uri = runCatching { Uri.parse(reference) }.getOrNull() ?: return null
        val authority = uri.authority ?: return null
        val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            ?: runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?: return null
        return authority to id.replace('\\', '/').trimEnd('/')
    }
}
