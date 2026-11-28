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

    /** V1.1: set by the app after the database opens; loads key -> nickname. Kept in memory. */
    @Volatile var loadNicknames: () -> Map<String, String> = { emptyMap() }
    @Volatile private var nicknames: Map<String, String>? = null

    private fun nicknameOf(key: String): String? =
        (nicknames ?: runCatching { loadNicknames() }.getOrDefault(emptyMap()).also { nicknames = it })[key]

    /** Call after a nickname changes. */
    fun invalidateNicknames() { nicknames = null }

    /** Looks up the saved contact for a phone number or sender ID; falls back to the user's nickname. */
    fun lookup(number: String): Contact {
        val c = lookupContact(number)
        if (c.name != null) return c
        val nick = runCatching { nicknameOf(nicknameKey(number)) }.getOrNull()
        return if (nick != null) c.copy(nickname = nick) else c
    }

    private fun lookupContact(number: String): Contact {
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

    companion object {
        const val MAX_NICKNAME = 40

        /**
         * Same key for 09121234567, +989121234567, 00989121234567 and Persian digits: the last 10 digits.
         * Sender IDs such as "MyBank" use their lowercase text.
         */
        fun nicknameKey(number: String): String {
            val digits = number.map { ch ->
                when (ch) { in '۰'..'۹' -> '0' + (ch - '۰'); in '٠'..'٩' -> '0' + (ch - '٠'); else -> ch }
            }.filter(Char::isDigit).joinToString("")
            val letters = number.any { it.isLetter() }
            return when {
                letters || digits.isEmpty() -> "id:" + number.trim().lowercase()
                digits.length >= 10 -> digits.takeLast(10)
                else -> digits
            }
        }
    }
}
