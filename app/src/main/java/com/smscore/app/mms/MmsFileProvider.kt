package com.smscore.app.mms

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Hands MMS PDU files to Android's MMS service (which runs in the phone process)
 * for sending and downloading. Not exported: access is only through URI grants
 * that the platform's MMS service obtains for the one file of each request.
 * Only plain file names inside the app's cache/mms folder are accepted.
 */
class MmsFileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw IllegalStateException()
        val file = fileFor(ctx, uri) ?: throw SecurityException("Bad MMS file uri")
        val m = when {
            mode.contains('w') -> ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
            else -> ParcelFileDescriptor.MODE_READ_ONLY
        }
        return ParcelFileDescriptor.open(file, m)
    }

    override fun getType(uri: Uri) = "application/vnd.wap.mms-message"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        private val NAME = Regex("[A-Za-z0-9_.-]{1,64}")

        fun authority(context: Context) = context.packageName + ".mmsfiles"
        fun dir(context: Context) = File(context.cacheDir, "mms").apply { mkdirs() }
        fun file(context: Context, name: String) = File(dir(context), name)
        fun uri(context: Context, name: String): Uri = Uri.parse("content://${authority(context)}/$name")

        fun fileFor(context: Context, uri: Uri): File? {
            if (uri.authority != authority(context)) return null
            val name = uri.lastPathSegment ?: return null
            if (uri.pathSegments.size != 1 || !NAME.matches(name)) return null
            return file(context, name)
        }
    }
}
