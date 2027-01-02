package io.github.redshark_dev.remora

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.IOException

/** A folder chosen with the picker of the system, and the file that is being written there. All of it blocks. */
class Place(private val app: Remora, name: String) {
    /** Apart from the settings, because the folder belongs to this device. */
    val notes by lazy { app.getSharedPreferences(name, Context.MODE_PRIVATE) }
    private val tree get() = notes.getString(TREE, null)?.toUri()

    /** Null until one was chosen. */
    val name get() = notes.getString(NAME, null)

    fun choose(new: Uri) {
        val files = app.contentResolver
        files.takePersistableUriPermission(new, ACCESS)
        notes.edit {
            // What lies in another folder is no longer ours to delete.
            if (tree != new) clear()
            putString(TREE, new.toString())
            putString(NAME, app.nameOf(folderOf(new)).orEmpty())
        }
        val used = listOf(app.backup.place.tree, app.exports.place.tree)
        files.persistedUriPermissions.filter { it.uri !in used }.forEach { files.releasePersistableUriPermission(it.uri, ACCESS) }
    }

    fun gone() = tree?.let { app.nameOf(folderOf(it)) } == null

    private fun folderOf(tree: Uri) = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    /** Counts as a part until it is [finished]. */
    fun create(type: String, name: String): Uri {
        val new = tree?.let { DocumentsContract.createDocument(app.contentResolver, folderOf(it), type, name) } ?: throw IOException("The folder takes no file")
        notes.edit { putString(PART, new.toString()) }
        return new
    }

    fun finished() = notes.edit { remove(PART) }

    /** Also what is left when Android ended the app while it wrote. */
    fun deletePart() {
        delete(notes.getString(PART, null)?.toUri() ?: return)
        finished()
    }

    fun delete(document: Uri) {
        try {
            DocumentsContract.deleteDocument(app.contentResolver, document)
        } catch (_: IOException) {
        } catch (_: RuntimeException) {
        }
    }
}

/** Null if the [document] is gone. */
fun Context.nameOf(document: Uri) = try {
    contentResolver.query(document, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
} catch (_: RuntimeException) {
    null
}

private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private const val TREE = "tree"
private const val NAME = "name"
private const val PART = "part"
