package com.smscore.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import java.util.concurrent.ConcurrentHashMap

class ContactsRepository(private val context: Context) {
    private val cache = ConcurrentHashMap<String, Contact>()
    @Volatile private var observing = false

    private fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private fun ensureObserver() {
        if (observing || !hasPermission()) return
        observing = true
        context.contentResolver.registerContentObserver(
            ContactsContract.Contacts.CONTENT_URI, true,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = cache.clear()
            }
        )
    }

    /** Looks up the saved contact for a phone number or sender ID. */
    fun lookup(number: String): Contact {
        if (number.isBlank()) return Contact(null, number)
        cache[number]?.let { return it }
        if (!hasPermission()) return Contact(null, number)
        ensureObserver()
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val contact = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.PhoneLookup.DISPLAY_NAME,
                    ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI,
                    ContactsContract.PhoneLookup.LOOKUP_KEY,
                ),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) Contact(
                    name = c.getString(0),
                    number = number,
                    photoUri = c.getString(1)?.let(Uri::parse),
                    lookupKey = c.getString(2),
                ) else null
            }
        }.getOrNull() ?: Contact(null, number)
        cache[number] = contact
        return contact
    }

    fun isContact(number: String): Boolean = lookup(number).name != null

    /** All phone numbers of saved contacts, for the "new message" picker. */
    fun allPhoneContacts(): List<Contact> {
        if (!hasPermission()) return emptyList()
        val out = ArrayList<Contact>()
        val seen = HashSet<String>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
                ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
            ),
            null, null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(1) ?: continue
                val key = (c.getString(0) ?: "") + "|" + number.filter { it.isDigit() || it == '+' }
                if (!seen.add(key)) continue
                out += Contact(c.getString(0), number, c.getString(2)?.let(Uri::parse), c.getString(3))
            }
        }
        return out
    }
}
