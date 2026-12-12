package com.personal.utility

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract

data class ContactDeleteResult(
    val botDeletedCount: Int,
    val deviceDeletedCount: Int,
    val hasDeviceWritePerm: Boolean,
    val detailMessage: String
)

data class ContactSaveResult(
    val savedContact: SavedContact?,
    val deviceSaved: Boolean,
    val hasDeviceWritePerm: Boolean,
    val detailMessage: String
)

object ContactManager {

    fun hasReadPermission(context: Context): Boolean {
        return try {
            context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    fun hasWritePermission(context: Context): Boolean {
        return try {
            context.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    fun hasFullContactsPermission(context: Context): Boolean =
        hasReadPermission(context) && hasWritePermission(context)

    fun getPermissionStatusSummary(context: Context): String {
        val r = hasReadPermission(context)
        val w = hasWritePermission(context)
        return "Contacts Read: ${if (r) "✅" else "❌"} | Write/Delete: ${if (w) "✅" else "❌"}"
    }

    fun formatPhoneForDevice(raw: String): String {
        val clean = SelfChatCopilot.banglaDigitsToAscii(raw).trim()
        val digits = clean.filter { it.isDigit() }
        if (digits.isEmpty()) return clean
        return when {
            digits.startsWith("8801") && digits.length >= 13 -> "+$digits"
            digits.startsWith("01") && digits.length == 11 -> "+88$digits"
            digits.startsWith("1") && digits.length == 10 -> "+880$digits"
            clean.startsWith("+") -> "+$digits"
            else -> digits
        }
    }

    fun readDeviceContacts(context: Context, limit: Int = 250): List<SavedContact> {
        if (!hasReadPermission(context)) return emptyList()
        val out = LinkedHashMap<String, SavedContact>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && out.size < limit) {
                    val disp = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val numRaw = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    val key = BotConfigStore.normalizePhoneKey(numRaw)
                    if (key.length < 7) continue
                    val fullDigits = numRaw.filter { it.isDigit() }.let { d ->
                        when {
                            d.startsWith("01") && d.length == 11 -> "88$d"
                            d.startsWith("1") && d.length == 10 -> "880$d"
                            else -> d
                        }
                    }
                    val jid = if (fullDigits.length >= 10) "$fullDigits@s.whatsapp.net" else "$key@s.whatsapp.net"
                    val finalName = disp.ifBlank { "+$key" }
                    if (!out.containsKey(key)) {
                        out[key] = SavedContact(phoneKey = key, jid = jid, name = finalName, lastSeenMs = 0L)
                    }
                }
            }
        } catch (e: Exception) {
            WhatsAppBotService.appendLog("ContactManager read error: ${e.message}")
        }
        return out.values.toList()
    }

    private fun findRawContactIdsByPhone(context: Context, phoneKey: String): List<Long> {
        if (!hasReadPermission(context) || phoneKey.isBlank()) return emptyList()
        val ids = LinkedHashSet<Long>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val rawIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val rawId = if (rawIdx >= 0) cursor.getLong(rawIdx) else -1L
                    val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    if (rawId > 0L && BotConfigStore.normalizePhoneKey(num) == phoneKey) {
                        ids.add(rawId)
                    }
                }
            }
        } catch (e: Exception) {
            WhatsAppBotService.appendLog("ContactManager lookup phone error: ${e.message}")
        }
        return ids.toList()
    }

    private fun findRawContactIdsByName(context: Context, nameQuery: String): List<Long> {
        val clean = nameQuery.trim()
        if (!hasReadPermission(context) || clean.length < 2) return emptyList()
        val ids = LinkedHashSet<Long>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val rawIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.RAW_CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                while (cursor.moveToNext()) {
                    val rawId = if (rawIdx >= 0) cursor.getLong(rawIdx) else -1L
                    val disp = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    if (rawId > 0L && disp.equals(clean, ignoreCase = true)) {
                        ids.add(rawId)
                    }
                }
            }
        } catch (e: Exception) {
            WhatsAppBotService.appendLog("ContactManager lookup name error: ${e.message}")
        }
        return ids.toList()
    }

    fun saveDeviceContact(context: Context, phoneRaw: String, displayName: String): Pair<Boolean, String> {
        if (!hasFullContactsPermission(context)) {
            WhatsAppBotService.appendLog("ContactManager: Contacts permission missing; skipped Android phonebook save.")
            return false to "Phone Contacts permission missing"
        }
        val phoneKey = BotConfigStore.normalizePhoneKey(phoneRaw)
        if (phoneKey.length < 7) {
            return false to "Invalid phone number"
        }
        val formattedPhone = formatPhoneForDevice(phoneRaw)
        val finalName = displayName.trim().take(60).ifBlank { formattedPhone }
        return try {
            val existingRawIds = findRawContactIdsByPhone(context, phoneKey)
            val ops = ArrayList<ContentProviderOperation>()
            if (existingRawIds.isNotEmpty()) {
                val rawId = existingRawIds.first()
                if (!finalName.startsWith("+") && finalName != formattedPhone) {
                    val where = "${ContactsContract.Data.RAW_CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE}=?"
                    val args = arrayOf(rawId.toString(), ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    ops.add(
                        ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                            .withSelection(where, args)
                            .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, finalName)
                            .build()
                    )
                    context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                    WhatsAppBotService.appendLog("Device Contact Updated: $finalName ($formattedPhone)")
                    true to "Updated in Phone Contacts"
                } else {
                    WhatsAppBotService.appendLog("Device Contact Already Exists: $formattedPhone")
                    true to "Already present in Phone Contacts"
                }
            } else {
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                        .build()
                )
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, finalName)
                        .build()
                )
                ops.add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, formattedPhone)
                        .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                        .build()
                )
                context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                WhatsAppBotService.appendLog("Device Contact Added: $finalName ($formattedPhone)")
                true to "Added to Phone Contacts"
            }
        } catch (e: Exception) {
            WhatsAppBotService.appendLog("Device Contact Save Error: ${e.message}")
            false to "Phone Contacts write error: ${e.message}"
        }
    }

    fun deleteDeviceContact(context: Context, queryPhoneOrName: String): Pair<Int, String> {
        if (!hasFullContactsPermission(context)) {
            WhatsAppBotService.appendLog("ContactManager: Contacts permission missing; skipped Android phonebook delete.")
            return 0 to "Phone Contacts permission missing"
        }
        val clean = queryPhoneOrName.trim()
        val phoneKey = BotConfigStore.normalizePhoneKey(clean)
        val rawIds = if (phoneKey.length >= 7) {
            findRawContactIdsByPhone(context, phoneKey)
        } else {
            findRawContactIdsByName(context, clean)
        }
        if (rawIds.isEmpty()) {
            return 0 to "Not found in Phone Contacts"
        }
        var deleted = 0
        for (rawId in rawIds) {
            try {
                val count = context.contentResolver.delete(
                    ContactsContract.RawContacts.CONTENT_URI,
                    "${ContactsContract.RawContacts._ID}=?",
                    arrayOf(rawId.toString())
                )
                if (count > 0) deleted += count
            } catch (e: Exception) {
                WhatsAppBotService.appendLog("Device Contact Delete Error ($rawId): ${e.message}")
            }
        }
        if (deleted > 0) {
            WhatsAppBotService.appendLog("Device Contact Deleted ($deleted): $clean")
        }
        return deleted to if (deleted > 0) "Deleted $deleted from Phone Contacts" else "No Phone Contacts row deleted"
    }

    fun resolveInstalledWhatsAppPackage(context: Context): String {
        val pm = context.packageManager
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            val installed = try {
                pm.getPackageInfo(pkg, 0)
                true
            } catch (_: Exception) {
                false
            }
            if (installed) return pkg
        }
        return ""
    }

    fun buildWhatsAppCallIntent(
        context: Context,
        phoneRaw: String,
        videoCall: Boolean = false
    ): Pair<Intent?, String> {
        val digits = SelfChatCopilot.banglaDigitsToAscii(phoneRaw).filter { it.isDigit() }.let { d ->
            when {
                d.startsWith("01") && d.length == 11 -> "88$d"
                d.startsWith("1") && d.length == 10 -> "880$d"
                else -> d
            }
        }
        val phoneKey = BotConfigStore.normalizePhoneKey(digits)
        if (phoneKey.length < 7) {
            return null to "কল করার জন্য সঠিক ফোন নাম্বার পাওয়া যায়নি।"
        }
        val waPkg = resolveInstalledWhatsAppPackage(context)
        if (waPkg.isEmpty()) {
            return null to "এই ফোনে WhatsApp বা WhatsApp Business অ্যাপ ইনস্টল করা পাওয়া যায়নি।"
        }

        val mimeType = if (videoCall) {
            "vnd.android.cursor.item/vnd.com.whatsapp.video.call"
        } else {
            "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        }

        if (hasReadPermission(context)) {
            val rawIds = findRawContactIdsByPhone(context, phoneKey)
            if (rawIds.isNotEmpty()) {
                val projection = arrayOf(
                    ContactsContract.Data._ID,
                    ContactsContract.Data.RAW_CONTACT_ID,
                    ContactsContract.Data.MIMETYPE
                )
                try {
                    val placeholders = rawIds.joinToString(",") { "?" }
                    val selection = "${ContactsContract.Data.RAW_CONTACT_ID} IN ($placeholders) AND ${ContactsContract.Data.MIMETYPE}=?"
                    val args = (rawIds.map { it.toString() } + mimeType).toTypedArray()
                    context.contentResolver.query(
                        ContactsContract.Data.CONTENT_URI,
                        projection,
                        selection,
                        args,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idIdx = cursor.getColumnIndex(ContactsContract.Data._ID)
                            val dataId = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                            if (dataId > 0L) {
                                val dataUri = Uri.withAppendedPath(ContactsContract.Data.CONTENT_URI, dataId.toString())
                                val callIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(dataUri, mimeType)
                                    setPackage(waPkg)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                return callIntent to "direct_voip"
                            }
                        }
                    }
                } catch (e: Exception) {
                    WhatsAppBotService.appendLog("ContactManager WhatsApp call query error: ${e.message}")
                }
            }
        }

        // Fallback: open direct WhatsApp chat/call screen via wa.me if phonebook VoIP row is absent
        val chatIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).apply {
            setPackage(waPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return chatIntent to "wa_me_chat"
    }
}
