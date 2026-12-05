package com.personal.utility

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class ContactRelationshipProfile(
    val phoneKey: String,
    val chatJid: String,
    val contactName: String,
    val category: String, // official, client_business, flirt, sister_apu, sister_bon, elder_respect, debate_logic, public_friendly
    val honorific: String, // তুই, তুমি, আপনি, স্যার, ভাই, আপু, বোন
    val manualLock: Boolean,
    val detectedDialect: String,
    val moodTags: String,
    val lastSummary: String,
    val officialScore: Double,
    val flirtScore: Double,
    val casualScore: Double,
    val apuScore: Double,
    val bonScore: Double,
    val msgCount: Int,
    val updatedAtMs: Long,
    val customNickname: String = ""
)

data class DialectEntry(
    val id: Long,
    val term: String,
    val meaning: String,
    val district: String,
    val language: String,
    val replyHint: String
)

data class InboxNoteRecord(
    val id: Long,
    val contactJid: String,
    val contactName: String,
    val summary: String,
    val urgency: String,
    val resolved: Boolean,
    val createdAtMs: Long
)

data class SkillRecord(
    val skillKey: String,
    val sourceLabel: String,
    val skillName: String,
    val description: String,
    val triggerKeywords: String,
    val content: String,
    val category: String,
    val enabled: Boolean,
    val updatedAtMs: Long
)

data class ImportHistoryRecord(
    val id: Long,
    val sourceType: String,
    val sourceLabel: String,
    val skillsAdded: Int,
    val memoriesAdded: Int,
    val dictAdded: Int,
    val keysFound: Int,
    val filesScanned: Int,
    val summary: String,
    val importedAtMs: Long
)

data class StoryFeedRecord(
    val id: Long,
    val msgId: String,
    val senderJid: String,
    val rawSenderJid: String,
    val senderName: String,
    val mediaKind: String,
    val caption: String,
    val summaryText: String,
    val transcript: String,
    val beautyScore: Int,
    val moodTag: String,
    val suggestedReply: String,
    val reactedEmoji: String,
    val botReplyText: String,
    val postedAtMs: Long
)

data class AgentInstructionRecord(
    val id: Long,
    val scopeKey: String, // GLOBAL, phoneKey, or groupJid
    val scopeLabel: String,
    val title: String,
    val instructionText: String,
    val category: String,
    val enabled: Boolean,
    val priority: Int,
    val updatedAtMs: Long
)

data class CustomSettingRecord(
    val settingKey: String,
    val settingValue: String,
    val description: String,
    val updatedAtMs: Long
)

data class ScheduledTaskRecord(
    val id: Long,
    val targetJid: String,
    val targetName: String,
    val messageText: String,
    val aiPrompt: String,
    val recurrence: String, // once, daily
    val scheduledAtMs: Long,
    val status: String, // pending, sent, failed, cancelled
    val lastError: String,
    val createdAtMs: Long,
    val sentAtMs: Long
)

data class VaultItemRecord(
    val id: Long,
    val chatJid: String,
    val senderName: String,
    val itemType: String, // text, document, image, video, audio
    val originalName: String,
    val vaultPath: String,
    val mimeType: String,
    val summaryText: String,
    val extractedText: String,
    val isSelfChat: Boolean,
    val createdAtMs: Long
)

data class AgentTaskRecord(
    val id: Long,
    val taskType: String, // watch_reply, watch_inbox, delayed_check, retry_command
    val title: String,
    val targetJid: String,
    val targetPhone: String,
    val targetName: String,
    val instructionText: String,
    val status: String, // running, completed, not_found, failed, cancelled
    val etaText: String,
    val progressNote: String,
    val resultSummary: String,
    val baselineMsgCount: Int,
    val createdAtMs: Long,
    val deadlineMs: Long,
    val nextCheckAtMs: Long,
    val lastCheckedAtMs: Long,
    val completedAtMs: Long,
    val notifiedOwner: Boolean
)

data class RealtimeFeedRecord(
    val id: Long,
    val dedupeKey: String,
    val sourceType: String, // dm, group, story, channel
    val chatJid: String,
    val sourceTitle: String,
    val senderName: String,
    val mediaKind: String,
    val contentText: String,
    val aiSummary: String,
    val eventAtMs: Long
)

data class WhatsappChannelRecord(
    val jid: String,
    val name: String,
    val subscriberCount: Int,
    val description: String,
    val updatedAtMs: Long
)

data class HistoryTurnInput(
    val chatJid: String,
    val role: String,
    val text: String,
    val timestampMs: Long
)

data class DbStats(
    val totalArchiveTurns: Int,
    val profileCount: Int,
    val officialCount: Int,
    val flirtCount: Int,
    val publicCount: Int,
    val apuCount: Int,
    val bonCount: Int,
    val savedContactCount: Int,
    val policyCount: Int,
    val dialectCount: Int,
    val unresolvedNoteCount: Int,
    val skillCount: Int = 0,
    val enabledSkillCount: Int = 0,
    val storyCount: Int = 0,
    val instructionCount: Int = 0,
    val customSettingCount: Int = 0,
    val pendingScheduleCount: Int = 0,
    val vaultItemCount: Int = 0,
    val activeAgentTaskCount: Int = 0,
    val realtimeEventCount: Int = 0,
    val channelCount: Int = 0
)

class WaDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    private val dbLock = Any()

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try {
            db.enableWriteAheadLogging()
        } catch (_: Exception) {
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS chat_archive (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                chat_jid TEXT NOT NULL,
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                timestamp_ms INTEGER NOT NULL,
                dedupe_key TEXT UNIQUE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_archive_chat_ts ON chat_archive(chat_jid, timestamp_ms)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS contact_profiles (
                phone_key TEXT PRIMARY KEY,
                chat_jid TEXT NOT NULL,
                contact_name TEXT NOT NULL,
                category TEXT NOT NULL,
                honorific TEXT NOT NULL,
                manual_lock INTEGER NOT NULL DEFAULT 0,
                detected_dialect TEXT NOT NULL DEFAULT 'Standard',
                mood_tags TEXT NOT NULL DEFAULT 'Casual/Natural',
                last_summary TEXT NOT NULL DEFAULT '',
                official_score REAL NOT NULL DEFAULT 0,
                flirt_score REAL NOT NULL DEFAULT 0,
                casual_score REAL NOT NULL DEFAULT 0,
                apu_score REAL NOT NULL DEFAULT 0,
                bon_score REAL NOT NULL DEFAULT 0,
                msg_count INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL DEFAULT 0,
                custom_nickname TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS saved_contacts (
                phone_key TEXT PRIMARY KEY,
                jid TEXT NOT NULL,
                name TEXT NOT NULL,
                last_seen_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS contact_policies (
                phone_key TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                mode TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                updated_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS group_focus_rules (
                group_jid TEXT PRIMARY KEY,
                target_key TEXT NOT NULL,
                target_name TEXT NOT NULL,
                exclude_others INTEGER NOT NULL DEFAULT 0,
                rule_text TEXT NOT NULL DEFAULT '',
                preferred_tone TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS dialect_dictionary (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                term TEXT UNIQUE NOT NULL,
                meaning TEXT NOT NULL,
                district TEXT NOT NULL,
                language TEXT NOT NULL,
                reply_hint TEXT NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS inbox_notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                contact_jid TEXT NOT NULL,
                contact_name TEXT NOT NULL,
                summary TEXT NOT NULL,
                urgency TEXT NOT NULL DEFAULT 'normal',
                resolved INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS skills (
                skill_key TEXT PRIMARY KEY,
                source_label TEXT NOT NULL,
                skill_name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                trigger_keywords TEXT NOT NULL DEFAULT '',
                content TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT 'general',
                enabled INTEGER NOT NULL DEFAULT 1,
                updated_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS import_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_type TEXT NOT NULL,
                source_label TEXT NOT NULL,
                skills_added INTEGER NOT NULL DEFAULT 0,
                memories_added INTEGER NOT NULL DEFAULT 0,
                dict_added INTEGER NOT NULL DEFAULT 0,
                keys_found INTEGER NOT NULL DEFAULT 0,
                files_scanned INTEGER NOT NULL DEFAULT 0,
                summary TEXT NOT NULL DEFAULT '',
                imported_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS story_feed (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                msg_id TEXT UNIQUE NOT NULL,
                sender_jid TEXT NOT NULL,
                raw_sender_jid TEXT NOT NULL DEFAULT '',
                sender_name TEXT NOT NULL,
                media_kind TEXT NOT NULL DEFAULT 'text',
                caption TEXT NOT NULL DEFAULT '',
                summary_text TEXT NOT NULL DEFAULT '',
                transcript TEXT NOT NULL DEFAULT '',
                beauty_score INTEGER NOT NULL DEFAULT 70,
                mood_tag TEXT NOT NULL DEFAULT 'natural',
                suggested_reply TEXT NOT NULL DEFAULT '',
                reacted_emoji TEXT NOT NULL DEFAULT '',
                bot_reply_text TEXT NOT NULL DEFAULT '',
                posted_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_story_posted ON story_feed(posted_at_ms)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS agent_instructions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                scope_key TEXT NOT NULL DEFAULT 'GLOBAL',
                scope_label TEXT NOT NULL DEFAULT 'Global',
                title TEXT NOT NULL,
                instruction_text TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT 'behavior',
                enabled INTEGER NOT NULL DEFAULT 1,
                priority INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_instr_scope ON agent_instructions(scope_key, enabled)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS custom_settings (
                setting_key TEXT PRIMARY KEY,
                setting_value TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                updated_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS scheduled_tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                target_jid TEXT NOT NULL,
                target_name TEXT NOT NULL,
                message_text TEXT NOT NULL DEFAULT '',
                ai_prompt TEXT NOT NULL DEFAULT '',
                recurrence TEXT NOT NULL DEFAULT 'once',
                scheduled_at_ms INTEGER NOT NULL,
                status TEXT NOT NULL DEFAULT 'pending',
                last_error TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL DEFAULT 0,
                sent_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sched_due ON scheduled_tasks(status, scheduled_at_ms)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS vault_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                chat_jid TEXT NOT NULL,
                sender_name TEXT NOT NULL DEFAULT '',
                item_type TEXT NOT NULL DEFAULT 'text',
                original_name TEXT NOT NULL DEFAULT '',
                vault_path TEXT NOT NULL DEFAULT '',
                mime_type TEXT NOT NULL DEFAULT '',
                summary_text TEXT NOT NULL DEFAULT '',
                extracted_text TEXT NOT NULL DEFAULT '',
                is_self_chat INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_vault_created ON vault_items(created_at_ms)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS agent_tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                task_type TEXT NOT NULL,
                title TEXT NOT NULL,
                target_jid TEXT NOT NULL DEFAULT '',
                target_phone TEXT NOT NULL DEFAULT '',
                target_name TEXT NOT NULL DEFAULT '',
                instruction_text TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'running',
                eta_text TEXT NOT NULL DEFAULT '',
                progress_note TEXT NOT NULL DEFAULT '',
                result_summary TEXT NOT NULL DEFAULT '',
                baseline_msg_count INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL DEFAULT 0,
                deadline_ms INTEGER NOT NULL DEFAULT 0,
                next_check_at_ms INTEGER NOT NULL DEFAULT 0,
                last_checked_at_ms INTEGER NOT NULL DEFAULT 0,
                completed_at_ms INTEGER NOT NULL DEFAULT 0,
                notified_owner INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_agent_tasks_status ON agent_tasks(status, next_check_at_ms)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS realtime_feed (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                dedupe_key TEXT UNIQUE,
                source_type TEXT NOT NULL,
                chat_jid TEXT NOT NULL,
                source_title TEXT NOT NULL,
                sender_name TEXT NOT NULL,
                media_kind TEXT NOT NULL DEFAULT 'text',
                content_text TEXT NOT NULL,
                ai_summary TEXT NOT NULL DEFAULT '',
                event_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_rt_event ON realtime_feed(source_type, event_at_ms)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS whatsapp_channels (
                jid TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                subscriber_count INTEGER NOT NULL DEFAULT 0,
                description TEXT NOT NULL DEFAULT '',
                updated_at_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        seedStarterDictionary(db)
        seedStarterSkills(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
        if (oldVersion < 3) {
            try {
                db.execSQL("ALTER TABLE contact_profiles ADD COLUMN custom_nickname TEXT NOT NULL DEFAULT ''")
            } catch (_: Exception) {
            }
        }
    }

    private fun seedStarterSkills(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val starters = listOf(
            arrayOf(
                "builtin_voice_note_bn_reader",
                "built-in",
                "WhatsApp Voice Note & Regional Bangla Reader",
                "Understands Bengali, Banglish, and English voice transcripts with emotional & dialect context.",
                "voice,audio,ptt,transcript,ভয়েস,ভয়েস,অডিও,শুন,কথা",
                "When replying to a WhatsApp voice note transcript:\n" +
                    "1. Focus on core intent, emotional tone, and urgent requests rather than minor speech-to-text typos.\n" +
                    "2. Normalize phonetic Banglish/regional speech clues using the SQLite 64-district dialect dictionary.\n" +
                    "3. Acknowledge naturally that you heard their voice note without sounding robotic, and answer concisely in matching language & honorific.",
                "voice"
            ),
            arrayOf(
                "builtin_bangla_64_dialect_skill",
                "built-in",
                "Bangladesh 64-District Dialect & Cultural Etiquette",
                "Interprets regional Bangla phrasing (Chattogram, Sylhet, Noakhali, Barisal, Rangpur, Cumilla, Rajshahi).",
                "চট্টগ্রাম,সিলেট,নোয়াখালী,বরিশাল,রংপুর,রাজশাহী,কুমিল্লা,খুলনা,আঞ্চলিক,dialect,বাহে,কিতা,গম,মুই",
                "Respect and mirror warm Bangladeshi conversational rhythm:\n" +
                    "- Catch regional pronouns/verbs (আঁই/গম/কেনে=Chattogram, কিতা/ভালা=Sylhet, মুই/মোরা=Barisal, বাহে=Rangpur, হিয়ানে=Noakhali).\n" +
                    "- Keep replies culturally respectful with correct honorifics (স্যার/আপু/বোন/ভাই/তুমি).",
                "dialect"
            ),
            arrayOf(
                "builtin_whatsapp_smart_chat",
                "built-in",
                "Natural Humanized WhatsApp Chat & Continuity",
                "Zero-token guideline for keeping WhatsApp DMs and groups natural, short, and context-aware.",
                "chat,whatsapp,dm,group,reply,হাই,কেমন,কথা,মেসেজ",
                "Keep WhatsApp replies crisp (1-3 lines), avoid repeating prior lines, respect owner boundaries, and continue directly from remembered history.",
                "chat"
            )
        )
        for (row in starters) {
            val cv = ContentValues().apply {
                put("skill_key", row[0])
                put("source_label", row[1])
                put("skill_name", row[2])
                put("description", row[3])
                put("trigger_keywords", row[4])
                put("content", row[5])
                put("category", row[6])
                put("enabled", 1)
                put("updated_at_ms", now)
            }
            db.insertWithOnConflict("skills", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun seedStarterDictionary(db: SQLiteDatabase) {
        val starters = listOf(
            arrayOf("কেমন আছো / কেমন আছেন", "How are you?", "Dhaka", "bn_dialect", "আছি আলহামদুলিল্লাহ বিন্দাস!"),
            arrayOf("কই / কই গেলা / কই আছো", "Where are you?", "Dhaka", "bn_dialect", "কাজের চাপে ডুবে আছেন, তবে আমি রেডি!"),
            arrayOf("কেনে আছো / কেনে আছেন / গম আছোনি / আঁই", "How are you? (Chattogram)", "Chattogram", "bn_dialect", "গম আছি, একদম ফিট! চট্টগ্রামের টানে আন্তরিক উত্তর দিন।"),
            arrayOf("কিতা খবর / ভালা আছইন নি / কিতা কররা / আইজ", "How are you? (Sylhet)", "Sylhet", "bn_dialect", "আলহামদুলিল্লাহ ভালা আছি! সিলেটি সুরে ভদ্র উত্তর দিন।"),
            arrayOf("কেন আছেন / ভালা আছেন নি / হিয়ানে / আইজগো", "How are you? (Noakhali)", "Noakhali", "bn_dialect", "হ্যাঁ, আলহামদুলিল্লাহ অনেক ভালা আছি! আন্তরিকভাবে কথা বলুন।"),
            arrayOf("মোরা / হেইয়া / ক্যামন আছো / ক্যাডা / মুই", "We/That/How are you (Barisal)", "Barisal", "bn_dialect", "মুই তো ভালোই আছি! বরিশালি মজার টানে উত্তর দিন।"),
            arrayOf("কী অবস্থা / বাহে / কেমন আছেন বাহে", "How is it going? (Rangpur)", "Rangpur", "bn_dialect", "খুব ভালো আছি বাহে! মিষ্টি ভাষায় উত্তর দিন।"),
            arrayOf("লিছো / হামি / কী কইছো", "Taken/I/What did you say (Rajshahi)", "Rajshahi", "bn_dialect", "সব ঠিকঠাক! গুছিয়ে উত্তর দিন।"),
            arrayOf("ক্যাঁ / ক্যামনে / এক্কেরে", "Why/How/Totally (Cumilla)", "Cumilla", "bn_dialect", "এক্কেরে জমে ক্ষীর! স্বাভাবিক টানে কথা বলুন।"),
            arrayOf("ভালো নাই / মন খারাপ / বোরিং", "Feeling down or bored", "Khulna", "bn_en", "মন খারাপ কেন! একটু মন ভালো করার মতো করে পাশে দাঁড়ান।"),
            arrayOf("ফ্ল্যাট / রুম / বাসা ভাড়া / মেস", "Asking for flat or room rent", "All Districts", "bn_en", "স্যার বাসা বা ফ্ল্যাট সংক্রান্ত কোনো কাজ করেন না—ভদ্রভাবে না করে দিন।"),
            arrayOf("good night / shokal hoy nai / ghum", "Playful morning/night banter", "All Districts", "en_slang", "হাহা, কারো সকাল হয় আর কারো রাত—হালকা মজা করে রিপ্লাই দিন।")
        )
        for (row in starters) {
            val cv = ContentValues().apply {
                put("term", row[0])
                put("meaning", row[1])
                put("district", row[2])
                put("language", row[3])
                put("reply_hint", row[4])
            }
            db.insertWithOnConflict("dialect_dictionary", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    fun insertArchiveTurn(chatJid: String, role: String, text: String, timestampMs: Long): Boolean = synchronized(dbLock) {
        val clean = text.trim().take(2000)
        if (chatJid.isBlank() || clean.isEmpty()) return@synchronized false
        val cleanRole = when (role) {
            "assistant" -> "assistant"
            "owner" -> "owner"
            else -> "user"
        }
        val bucketSec = timestampMs / 2_000L
        val dedupe = "${chatJid}|$cleanRole|${clean.take(160)}|$bucketSec"
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("chat_jid", chatJid)
            put("role", cleanRole)
            put("text", clean)
            put("timestamp_ms", timestampMs)
            put("dedupe_key", dedupe)
        }
        val rowId = db.insertWithOnConflict("chat_archive", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        if (rowId != -1L) {
            db.execSQL(
                """
                DELETE FROM chat_archive
                WHERE chat_jid = ? AND id NOT IN (
                    SELECT id FROM chat_archive WHERE chat_jid = ? ORDER BY timestamp_ms DESC, id DESC LIMIT 10000
                )
                """.trimIndent(),
                arrayOf(chatJid, chatJid)
            )
            return@synchronized true
        }
        false
    }

    fun getTurnsForChat(chatJid: String, limit: Int): List<ChatTurn> = synchronized(dbLock) {
        val list = ArrayList<ChatTurn>()
        readableDatabase.rawQuery(
            "SELECT role, text, timestamp_ms FROM chat_archive WHERE chat_jid = ? ORDER BY timestamp_ms DESC, id DESC LIMIT ?",
            arrayOf(chatJid, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ChatTurn(
                        role = c.getString(0),
                        text = c.getString(1),
                        timestampMs = c.getLong(2)
                    )
                )
            }
        }
        list.reverse()
        list
    }

    fun getDistinctChatJidsFromArchive(): List<String> = synchronized(dbLock) {
        val out = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT chat_jid FROM chat_archive WHERE chat_jid LIKE '%@s.whatsapp.net' OR chat_jid LIKE '%@lid'",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val j = c.getString(0)
                if (!j.isNullOrBlank()) out.add(j)
            }
        }
        out
    }

    fun getArchiveCount(chatJid: String): Int = synchronized(dbLock) {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM chat_archive WHERE chat_jid = ?",
            arrayOf(chatJid)
        ).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getContactProfile(phoneKey: String): ContactRelationshipProfile? = synchronized(dbLock) {
        if (phoneKey.isBlank()) return@synchronized null
        readableDatabase.rawQuery(
            """
            SELECT phone_key, chat_jid, contact_name, category, honorific, manual_lock,
                   detected_dialect, mood_tags, last_summary, official_score, flirt_score,
                   casual_score, apu_score, bon_score, msg_count, updated_at_ms, custom_nickname
            FROM contact_profiles WHERE phone_key = ? LIMIT 1
            """.trimIndent(),
            arrayOf(phoneKey)
        ).use { c ->
            if (!c.moveToFirst()) return@synchronized null
            ContactRelationshipProfile(
                phoneKey = c.getString(0),
                chatJid = c.getString(1),
                contactName = c.getString(2),
                category = c.getString(3),
                honorific = c.getString(4),
                manualLock = c.getInt(5) != 0,
                detectedDialect = c.getString(6),
                moodTags = c.getString(7),
                lastSummary = c.getString(8),
                officialScore = c.getDouble(9),
                flirtScore = c.getDouble(10),
                casualScore = c.getDouble(11),
                apuScore = c.getDouble(12),
                bonScore = c.getDouble(13),
                msgCount = c.getInt(14),
                updatedAtMs = c.getLong(15),
                customNickname = c.getString(16) ?: ""
            )
        }
    }

    fun upsertContactProfile(p: ContactRelationshipProfile) = synchronized(dbLock) {
        if (p.phoneKey.isBlank()) return@synchronized
        val cv = ContentValues().apply {
            put("phone_key", p.phoneKey)
            put("chat_jid", p.chatJid)
            put("contact_name", p.contactName)
            put("category", p.category)
            put("honorific", p.honorific)
            put("manual_lock", if (p.manualLock) 1 else 0)
            put("detected_dialect", p.detectedDialect)
            put("mood_tags", p.moodTags)
            put("last_summary", p.lastSummary.take(900))
            put("official_score", p.officialScore)
            put("flirt_score", p.flirtScore)
            put("casual_score", p.casualScore)
            put("apu_score", p.apuScore)
            put("bon_score", p.bonScore)
            put("msg_count", p.msgCount)
            put("updated_at_ms", p.updatedAtMs)
            put("custom_nickname", p.customNickname.take(80))
        }
        writableDatabase.insertWithOnConflict("contact_profiles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getAllContactProfiles(limit: Int = 100): List<ContactRelationshipProfile> = synchronized(dbLock) {
        val list = ArrayList<ContactRelationshipProfile>()
        readableDatabase.rawQuery(
            """
            SELECT phone_key, chat_jid, contact_name, category, honorific, manual_lock,
                   detected_dialect, mood_tags, last_summary, official_score, flirt_score,
                   casual_score, apu_score, bon_score, msg_count, updated_at_ms, custom_nickname
            FROM contact_profiles ORDER BY updated_at_ms DESC LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ContactRelationshipProfile(
                        phoneKey = c.getString(0),
                        chatJid = c.getString(1),
                        contactName = c.getString(2),
                        category = c.getString(3),
                        honorific = c.getString(4),
                        manualLock = c.getInt(5) != 0,
                        detectedDialect = c.getString(6),
                        moodTags = c.getString(7),
                        lastSummary = c.getString(8),
                        officialScore = c.getDouble(9),
                        flirtScore = c.getDouble(10),
                        casualScore = c.getDouble(11),
                        apuScore = c.getDouble(12),
                        bonScore = c.getDouble(13),
                        msgCount = c.getInt(14),
                        updatedAtMs = c.getLong(15),
                        customNickname = c.getString(16) ?: ""
                    )
                )
            }
        }
        list
    }

    fun upsertSavedContact(c: SavedContact) = synchronized(dbLock) {
        val cv = ContentValues().apply {
            put("phone_key", c.phoneKey)
            put("jid", c.jid)
            put("name", c.name)
            put("last_seen_ms", c.lastSeenMs)
        }
        writableDatabase.insertWithOnConflict("saved_contacts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getSavedContacts(): List<SavedContact> = synchronized(dbLock) {
        val list = ArrayList<SavedContact>()
        readableDatabase.rawQuery(
            "SELECT phone_key, jid, name, last_seen_ms FROM saved_contacts ORDER BY last_seen_ms ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SavedContact(
                        phoneKey = c.getString(0),
                        jid = c.getString(1),
                        name = c.getString(2),
                        lastSeenMs = c.getLong(3)
                    )
                )
            }
        }
        list
    }

    fun deleteSavedContact(phoneKey: String, nameOrJid: String = ""): Int = synchronized(dbLock) {
        val db = writableDatabase
        val keysToDelete = LinkedHashSet<String>()
        val cleanKey = phoneKey.trim()
        val cleanQuery = nameOrJid.trim()
        if (cleanKey.isNotEmpty()) keysToDelete.add(cleanKey)

        if (cleanQuery.isNotEmpty()) {
            readableDatabase.rawQuery(
                "SELECT phone_key FROM saved_contacts WHERE LOWER(name) = LOWER(?) OR jid = ? OR phone_key = ?",
                arrayOf(cleanQuery, cleanQuery, cleanQuery)
            ).use { c ->
                while (c.moveToNext()) {
                    val k = c.getString(0)
                    if (!k.isNullOrBlank()) keysToDelete.add(k)
                }
            }
            readableDatabase.rawQuery(
                "SELECT phone_key FROM contact_profiles WHERE LOWER(contact_name) = LOWER(?) OR chat_jid = ? OR phone_key = ?",
                arrayOf(cleanQuery, cleanQuery, cleanQuery)
            ).use { c ->
                while (c.moveToNext()) {
                    val k = c.getString(0)
                    if (!k.isNullOrBlank()) keysToDelete.add(k)
                }
            }
        }

        var removed = 0
        for (k in keysToDelete) {
            removed += db.delete("saved_contacts", "phone_key = ?", arrayOf(k))
            removed += db.delete("contact_profiles", "phone_key = ?", arrayOf(k))
            removed += db.delete("contact_policies", "phone_key = ?", arrayOf(k))
        }
        removed
    }

    fun upsertContactPolicy(policy: ContactPolicy) = synchronized(dbLock) {
        val db = writableDatabase
        if (policy.mode == "normal" && policy.note.isBlank()) {
            db.delete("contact_policies", "phone_key = ?", arrayOf(policy.key))
        } else {
            val cv = ContentValues().apply {
                put("phone_key", policy.key)
                put("name", policy.name)
                put("mode", policy.mode)
                put("note", policy.note)
                put("updated_at_ms", System.currentTimeMillis())
            }
            db.insertWithOnConflict("contact_policies", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun getContactPolicies(): List<ContactPolicy> = synchronized(dbLock) {
        val list = ArrayList<ContactPolicy>()
        readableDatabase.rawQuery(
            "SELECT phone_key, name, mode, note FROM contact_policies ORDER BY updated_at_ms ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ContactPolicy(
                        key = c.getString(0),
                        name = c.getString(1),
                        mode = c.getString(2),
                        note = c.getString(3)
                    )
                )
            }
        }
        list
    }

    fun upsertGroupFocusRule(rule: GroupFocusRule) = synchronized(dbLock) {
        val cv = ContentValues().apply {
            put("group_jid", rule.groupJid)
            put("target_key", rule.targetKey)
            put("target_name", rule.targetName)
            put("exclude_others", if (rule.excludeOthers) 1 else 0)
            put("rule_text", rule.ruleText)
            put("preferred_tone", rule.preferredTone)
        }
        writableDatabase.insertWithOnConflict("group_focus_rules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getGroupFocusRule(groupJid: String): GroupFocusRule? = synchronized(dbLock) {
        fun queryOne(gJid: String): GroupFocusRule? {
            readableDatabase.rawQuery(
                "SELECT group_jid, target_key, target_name, exclude_others, rule_text, preferred_tone FROM group_focus_rules WHERE group_jid = ? LIMIT 1",
                arrayOf(gJid)
            ).use { c ->
                if (!c.moveToFirst()) return null
                return GroupFocusRule(
                    groupJid = groupJid,
                    targetKey = c.getString(1),
                    targetName = c.getString(2),
                    excludeOthers = c.getInt(3) != 0,
                    ruleText = c.getString(4),
                    preferredTone = c.getString(5)
                )
            }
        }
        queryOne(groupJid) ?: if (groupJid != "GLOBAL") queryOne("GLOBAL") else null
    }

    fun clearGroupFocusRule(groupJid: String) = synchronized(dbLock) {
        writableDatabase.delete("group_focus_rules", "group_jid = ?", arrayOf(groupJid))
        Unit
    }

    fun clearAllGroupFocusRules(): Int = synchronized(dbLock) {
        writableDatabase.delete("group_focus_rules", null, null)
    }

    fun getAllDialectEntries(): List<DialectEntry> = synchronized(dbLock) {
        val list = ArrayList<DialectEntry>()
        readableDatabase.rawQuery(
            "SELECT id, term, meaning, district, language, reply_hint FROM dialect_dictionary ORDER BY id ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    DialectEntry(
                        id = c.getLong(0),
                        term = c.getString(1),
                        meaning = c.getString(2),
                        district = c.getString(3),
                        language = c.getString(4),
                        replyHint = c.getString(5)
                    )
                )
            }
        }
        list
    }

    fun addDialectEntry(term: String, meaning: String, district: String, language: String, replyHint: String): Boolean = synchronized(dbLock) {
        if (term.isBlank()) return@synchronized false
        val cv = ContentValues().apply {
            put("term", term.trim())
            put("meaning", meaning.trim().ifBlank { term.trim() })
            put("district", district.trim().ifBlank { "General" })
            put("language", language.trim().ifBlank { "bn_dialect" })
            put("reply_hint", replyHint.trim())
        }
        writableDatabase.insertWithOnConflict("dialect_dictionary", null, cv, SQLiteDatabase.CONFLICT_REPLACE) != -1L
    }

    fun addInboxNote(contactJid: String, contactName: String, summary: String, urgency: String) = synchronized(dbLock) {
        val cleanSum = summary.trim().take(400)
        if (cleanSum.isEmpty()) return@synchronized
        val dupCutoff = System.currentTimeMillis() - 10 * 60_000L
        var duplicate = false
        readableDatabase.rawQuery(
            "SELECT id FROM inbox_notes WHERE contact_jid = ? AND summary = ? AND created_at_ms >= ? LIMIT 1",
            arrayOf(contactJid, cleanSum, dupCutoff.toString())
        ).use { c ->
            if (c.moveToFirst()) duplicate = true
        }
        if (duplicate) return@synchronized
        val cv = ContentValues().apply {
            put("contact_jid", contactJid)
            put("contact_name", contactName.ifBlank { "+${contactJid.substringBefore('@')}" })
            put("summary", cleanSum)
            put("urgency", if (urgency == "important") "important" else "normal")
            put("resolved", 0)
            put("created_at_ms", System.currentTimeMillis())
        }
        writableDatabase.insert("inbox_notes", null, cv)
    }

    fun getUnresolvedInboxNotes(limit: Int = 25): List<InboxNoteRecord> = synchronized(dbLock) {
        val list = ArrayList<InboxNoteRecord>()
        readableDatabase.rawQuery(
            "SELECT id, contact_jid, contact_name, summary, urgency, resolved, created_at_ms FROM inbox_notes WHERE resolved = 0 ORDER BY created_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    InboxNoteRecord(
                        id = c.getLong(0),
                        contactJid = c.getString(1),
                        contactName = c.getString(2),
                        summary = c.getString(3),
                        urgency = c.getString(4),
                        resolved = c.getInt(5) != 0,
                        createdAtMs = c.getLong(6)
                    )
                )
            }
        }
        list
    }

    fun markAllInboxNotesResolved(): Int = synchronized(dbLock) {
        val cv = ContentValues().apply { put("resolved", 1) }
        writableDatabase.update("inbox_notes", cv, "resolved = 0", null)
    }

    fun upsertSkill(skill: SkillRecord): Boolean = synchronized(dbLock) {
        if (skill.skillKey.isBlank() || skill.content.isBlank()) return@synchronized false
        val cv = ContentValues().apply {
            put("skill_key", skill.skillKey.take(180))
            put("source_label", skill.sourceLabel.take(120))
            put("skill_name", skill.skillName.take(140))
            put("description", skill.description.take(400))
            put("trigger_keywords", skill.triggerKeywords.take(600))
            put("content", skill.content.take(4500))
            put("category", skill.category.ifBlank { "general" }.take(40))
            put("enabled", if (skill.enabled) 1 else 0)
            put("updated_at_ms", skill.updatedAtMs)
        }
        writableDatabase.insertWithOnConflict("skills", null, cv, SQLiteDatabase.CONFLICT_REPLACE) != -1L
    }

    fun getAllSkills(limit: Int = 300): List<SkillRecord> = synchronized(dbLock) {
        val list = ArrayList<SkillRecord>()
        readableDatabase.rawQuery(
            "SELECT skill_key, source_label, skill_name, description, trigger_keywords, content, category, enabled, updated_at_ms FROM skills ORDER BY updated_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SkillRecord(
                        skillKey = c.getString(0),
                        sourceLabel = c.getString(1),
                        skillName = c.getString(2),
                        description = c.getString(3),
                        triggerKeywords = c.getString(4),
                        content = c.getString(5),
                        category = c.getString(6),
                        enabled = c.getInt(7) != 0,
                        updatedAtMs = c.getLong(8)
                    )
                )
            }
        }
        list
    }

    fun getEnabledSkills(limit: Int = 200): List<SkillRecord> = synchronized(dbLock) {
        val list = ArrayList<SkillRecord>()
        readableDatabase.rawQuery(
            "SELECT skill_key, source_label, skill_name, description, trigger_keywords, content, category, enabled, updated_at_ms FROM skills WHERE enabled = 1 ORDER BY updated_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SkillRecord(
                        skillKey = c.getString(0),
                        sourceLabel = c.getString(1),
                        skillName = c.getString(2),
                        description = c.getString(3),
                        triggerKeywords = c.getString(4),
                        content = c.getString(5),
                        category = c.getString(6),
                        enabled = c.getInt(7) != 0,
                        updatedAtMs = c.getLong(8)
                    )
                )
            }
        }
        list
    }

    fun setSkillEnabled(query: String, enabled: Boolean): Int = synchronized(dbLock) {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return@synchronized 0
        val cv = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
        val exact = writableDatabase.update("skills", cv, "LOWER(skill_key) = ? OR LOWER(skill_name) = ?", arrayOf(clean, clean))
        if (exact > 0) return@synchronized exact
        writableDatabase.update("skills", cv, "LOWER(skill_name) LIKE ? OR LOWER(skill_key) LIKE ?", arrayOf("%$clean%", "%$clean%"))
    }

    fun recordImportHistory(rec: ImportHistoryRecord) = synchronized(dbLock) {
        val cv = ContentValues().apply {
            put("source_type", rec.sourceType.take(40))
            put("source_label", rec.sourceLabel.take(200))
            put("skills_added", rec.skillsAdded)
            put("memories_added", rec.memoriesAdded)
            put("dict_added", rec.dictAdded)
            put("keys_found", rec.keysFound)
            put("files_scanned", rec.filesScanned)
            put("summary", rec.summary.take(500))
            put("imported_at_ms", rec.importedAtMs)
        }
        writableDatabase.insert("import_history", null, cv)
    }

    fun getRecentImports(limit: Int = 15): List<ImportHistoryRecord> = synchronized(dbLock) {
        val list = ArrayList<ImportHistoryRecord>()
        readableDatabase.rawQuery(
            "SELECT id, source_type, source_label, skills_added, memories_added, dict_added, keys_found, files_scanned, summary, imported_at_ms FROM import_history ORDER BY imported_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ImportHistoryRecord(
                        id = c.getLong(0),
                        sourceType = c.getString(1),
                        sourceLabel = c.getString(2),
                        skillsAdded = c.getInt(3),
                        memoriesAdded = c.getInt(4),
                        dictAdded = c.getInt(5),
                        keysFound = c.getInt(6),
                        filesScanned = c.getInt(7),
                        summary = c.getString(8),
                        importedAtMs = c.getLong(9)
                    )
                )
            }
        }
        list
    }

    fun upsertStoryFeed(rec: StoryFeedRecord) = synchronized(dbLock) {
        if (rec.msgId.isBlank() || rec.senderJid.isBlank()) return@synchronized
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("msg_id", rec.msgId.take(120))
            put("sender_jid", rec.senderJid.take(120))
            put("raw_sender_jid", rec.rawSenderJid.take(120))
            put("sender_name", rec.senderName.ifBlank { "+${rec.senderJid.substringBefore('@')}" }.take(100))
            put("media_kind", rec.mediaKind.ifBlank { "text" }.take(30))
            put("caption", rec.caption.take(600))
            put("summary_text", rec.summaryText.take(800))
            put("transcript", rec.transcript.take(600))
            put("beauty_score", rec.beautyScore.coerceIn(1, 100))
            put("mood_tag", rec.moodTag.ifBlank { "natural" }.take(60))
            put("suggested_reply", rec.suggestedReply.take(400))
            put("reacted_emoji", rec.reactedEmoji.take(16))
            put("bot_reply_text", rec.botReplyText.take(400))
            put("posted_at_ms", if (rec.postedAtMs > 0L) rec.postedAtMs else System.currentTimeMillis())
        }
        db.insertWithOnConflict("story_feed", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        val cutoffMs = System.currentTimeMillis() - 48L * 3_600_000L
        db.delete("story_feed", "posted_at_ms < ?", arrayOf(cutoffMs.toString()))
        db.execSQL(
            """
            DELETE FROM story_feed
            WHERE id NOT IN (
                SELECT id FROM story_feed ORDER BY posted_at_ms DESC, id DESC LIMIT 60
            )
            """.trimIndent()
        )
    }

    fun getRecentStories(limit: Int = 25, maxAgeHours: Int = 36): List<StoryFeedRecord> = synchronized(dbLock) {
        val list = ArrayList<StoryFeedRecord>()
        val cutoff = System.currentTimeMillis() - (maxAgeHours.coerceIn(1, 168) * 3_600_000L)
        readableDatabase.rawQuery(
            """
            SELECT id, msg_id, sender_jid, raw_sender_jid, sender_name, media_kind, caption,
                   summary_text, transcript, beauty_score, mood_tag, suggested_reply,
                   reacted_emoji, bot_reply_text, posted_at_ms
            FROM story_feed
            WHERE posted_at_ms >= ?
            ORDER BY posted_at_ms DESC, id DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(cutoff.toString(), limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    StoryFeedRecord(
                        id = c.getLong(0),
                        msgId = c.getString(1),
                        senderJid = c.getString(2),
                        rawSenderJid = c.getString(3),
                        senderName = c.getString(4),
                        mediaKind = c.getString(5),
                        caption = c.getString(6),
                        summaryText = c.getString(7),
                        transcript = c.getString(8),
                        beautyScore = c.getInt(9),
                        moodTag = c.getString(10),
                        suggestedReply = c.getString(11),
                        reactedEmoji = c.getString(12),
                        botReplyText = c.getString(13),
                        postedAtMs = c.getLong(14)
                    )
                )
            }
        }
        list
    }

    fun markStoryReplied(msgId: String, replyText: String, reactedEmoji: String) = synchronized(dbLock) {
        if (msgId.isBlank()) return@synchronized
        val cv = ContentValues().apply {
            if (replyText.isNotBlank()) put("bot_reply_text", replyText.take(400))
            if (reactedEmoji.isNotBlank()) put("reacted_emoji", reactedEmoji.take(16))
        }
        if (cv.size() > 0) {
            writableDatabase.update("story_feed", cv, "msg_id = ?", arrayOf(msgId))
        }
    }

    fun findChatJidsByPhoneKey(phoneKey: String): List<String> = synchronized(dbLock) {
        val cleanKey = phoneKey.filter { it.isDigit() }
        if (cleanKey.length < 7) return@synchronized emptyList()
        val tail = if (cleanKey.length >= 10) cleanKey.takeLast(10) else cleanKey
        val out = LinkedHashSet<String>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT chat_jid FROM chat_archive WHERE chat_jid LIKE ? AND chat_jid NOT LIKE '%@g.us' AND chat_jid != 'status@broadcast' LIMIT 12",
            arrayOf("%$tail%")
        ).use { c ->
            while (c.moveToNext()) {
                val j = c.getString(0)?.trim().orEmpty()
                if (j.isNotBlank()) out.add(j)
            }
        }
        readableDatabase.rawQuery(
            "SELECT chat_jid FROM contact_profiles WHERE phone_key = ? LIMIT 4",
            arrayOf(tail)
        ).use { c ->
            while (c.moveToNext()) {
                val j = c.getString(0)?.trim().orEmpty()
                if (j.isNotBlank()) out.add(j)
            }
        }
        readableDatabase.rawQuery(
            "SELECT jid FROM saved_contacts WHERE phone_key = ? LIMIT 4",
            arrayOf(tail)
        ).use { c ->
            while (c.moveToNext()) {
                val j = c.getString(0)?.trim().orEmpty()
                if (j.isNotBlank()) out.add(j)
            }
        }
        out.toList()
    }

    fun getVaultItemsForContact(
        chatJids: List<String>,
        senderName: String,
        phoneKey: String,
        limit: Int = 10
    ): List<VaultItemRecord> = synchronized(dbLock) {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        val cleanJids = chatJids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        for (j in cleanJids) {
            clauses.add("chat_jid = ?")
            args.add(j)
        }
        val tail = phoneKey.filter { it.isDigit() }.let { if (it.length >= 10) it.takeLast(10) else it }
        if (tail.length >= 8) {
            clauses.add("chat_jid LIKE ?")
            args.add("%$tail%")
        }
        val cleanName = senderName.trim()
        if (cleanName.length >= 2 && !cleanName.startsWith("+") && cleanName != "Friend") {
            clauses.add("LOWER(sender_name) = ?")
            args.add(cleanName.lowercase())
        }
        if (clauses.isEmpty()) return@synchronized emptyList()
        args.add(limit.toString())
        val sql = """
            SELECT id, chat_jid, sender_name, item_type, original_name, vault_path,
                   mime_type, summary_text, extracted_text, is_self_chat, created_at_ms
            FROM vault_items
            WHERE ${clauses.joinToString(" OR ")}
            ORDER BY created_at_ms DESC, id DESC LIMIT ?
        """.trimIndent()
        val list = ArrayList<VaultItemRecord>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                list.add(
                    VaultItemRecord(
                        id = c.getLong(0),
                        chatJid = c.getString(1),
                        senderName = c.getString(2),
                        itemType = c.getString(3),
                        originalName = c.getString(4),
                        vaultPath = c.getString(5),
                        mimeType = c.getString(6),
                        summaryText = c.getString(7),
                        extractedText = c.getString(8),
                        isSelfChat = c.getInt(9) != 0,
                        createdAtMs = c.getLong(10)
                    )
                )
            }
        }
        list
    }

    fun getInboxNotesForContact(
        chatJids: List<String>,
        contactName: String,
        phoneKey: String,
        limit: Int = 8
    ): List<InboxNoteRecord> = synchronized(dbLock) {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        for (j in chatJids.map { it.trim() }.filter { it.isNotBlank() }.distinct()) {
            clauses.add("contact_jid = ?")
            args.add(j)
        }
        val tail = phoneKey.filter { it.isDigit() }.let { if (it.length >= 10) it.takeLast(10) else it }
        if (tail.length >= 8) {
            clauses.add("contact_jid LIKE ?")
            args.add("%$tail%")
        }
        val cleanName = contactName.trim()
        if (cleanName.length >= 2 && !cleanName.startsWith("+") && cleanName != "Friend") {
            clauses.add("LOWER(contact_name) = ?")
            args.add(cleanName.lowercase())
        }
        if (clauses.isEmpty()) return@synchronized emptyList()
        args.add(limit.toString())
        val sql = """
            SELECT id, contact_jid, contact_name, summary, urgency, resolved, created_at_ms
            FROM inbox_notes
            WHERE (${clauses.joinToString(" OR ")})
            ORDER BY created_at_ms DESC LIMIT ?
        """.trimIndent()
        val list = ArrayList<InboxNoteRecord>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                list.add(
                    InboxNoteRecord(
                        id = c.getLong(0),
                        contactJid = c.getString(1),
                        contactName = c.getString(2),
                        summary = c.getString(3),
                        urgency = c.getString(4),
                        resolved = c.getInt(5) != 0,
                        createdAtMs = c.getLong(6)
                    )
                )
            }
        }
        list
    }

    fun searchChatArchive(query: String, chatJidFilter: String = "", limit: Int = 20): List<Pair<String, ChatTurn>> = synchronized(dbLock) {
        val cleanQ = query.trim().lowercase()
        val list = ArrayList<Pair<String, ChatTurn>>()
        fun runQuery(sql: String, args: Array<String>) {
            readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    list.add(
                        c.getString(0) to ChatTurn(
                            role = c.getString(1),
                            text = c.getString(2),
                            timestampMs = c.getLong(3)
                        )
                    )
                }
            }
        }
        if (cleanQ.isBlank()) {
            if (chatJidFilter.isNotBlank()) {
                runQuery("SELECT chat_jid, role, text, timestamp_ms FROM chat_archive WHERE chat_jid = ? ORDER BY timestamp_ms DESC, id DESC LIMIT ?", arrayOf(chatJidFilter, limit.toString()))
            } else {
                runQuery("SELECT chat_jid, role, text, timestamp_ms FROM chat_archive ORDER BY timestamp_ms DESC, id DESC LIMIT ?", arrayOf(limit.toString()))
            }
            return@synchronized list
        }

        val like = "%$cleanQ%"
        if (chatJidFilter.isNotBlank()) {
            runQuery("SELECT chat_jid, role, text, timestamp_ms FROM chat_archive WHERE chat_jid = ? AND LOWER(text) LIKE ? ORDER BY timestamp_ms DESC, id DESC LIMIT ?", arrayOf(chatJidFilter, like, limit.toString()))
        } else {
            runQuery("SELECT chat_jid, role, text, timestamp_ms FROM chat_archive WHERE LOWER(text) LIKE ? ORDER BY timestamp_ms DESC, id DESC LIMIT ?", arrayOf(like, limit.toString()))
        }

        if (list.isEmpty() && cleanQ.contains(' ')) {
            val skipTokens = setOf(
                "হিস্ট্রি", "চেক", "করে", "বলো", "বলে", "দাও", "দেখাও", "আমার", "তার", "সাথে", "ভিতরে", "ভিতরের",
                "এসএমএস", "মেসেজ", "কথা", "হয়েছে", "হয়েছে", "নাম্বার", "নাম্বারে", "নম্বর", "কী", "হয়", "হয়", "কে",
                "history", "check", "tell", "show", "what", "who", "with", "this", "that", "number", "messages", "chat"
            )
            val tokens = cleanQ.split(Regex("""[\s,.!?;:'"()\[\]{}।]+"""))
                .map { it.trim() }
                .filter { it.length >= 3 && it !in skipTokens }
                .distinct()
                .take(5)
            if (tokens.isNotEmpty()) {
                val orClause = tokens.joinToString(" OR ") { "LOWER(text) LIKE ?" }
                val tokenArgs = tokens.map { "%$it%" }
                if (chatJidFilter.isNotBlank()) {
                    runQuery(
                        "SELECT chat_jid, role, text, timestamp_ms FROM chat_archive WHERE chat_jid = ? AND ($orClause) ORDER BY timestamp_ms DESC, id DESC LIMIT ?",
                        (listOf(chatJidFilter) + tokenArgs + listOf(limit.toString())).toTypedArray()
                    )
                } else {
                    runQuery(
                        "SELECT chat_jid, role, text, timestamp_ms FROM chat_archive WHERE ($orClause) ORDER BY timestamp_ms DESC, id DESC LIMIT ?",
                        (tokenArgs + listOf(limit.toString())).toTypedArray()
                    )
                }
            }
        }
        list
    }

    fun upsertAgentInstruction(
        id: Long = 0L,
        scopeKey: String,
        scopeLabel: String,
        title: String,
        instructionText: String,
        category: String = "behavior",
        enabled: Boolean = true,
        priority: Int = 10
    ): Long = synchronized(dbLock) {
        val cleanText = instructionText.trim().take(2500)
        if (cleanText.isEmpty()) return@synchronized -1L
        val cleanScope = scopeKey.trim().ifBlank { "GLOBAL" }
        val cleanLabel = scopeLabel.trim().ifBlank { if (cleanScope == "GLOBAL") "Global (All)" else cleanScope }
        val cleanTitle = title.trim().ifBlank { cleanText.take(48) }.take(120)
        val now = System.currentTimeMillis()
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("scope_key", cleanScope)
            put("scope_label", cleanLabel)
            put("title", cleanTitle)
            put("instruction_text", cleanText)
            put("category", category.trim().ifBlank { "behavior" }.take(40))
            put("enabled", if (enabled) 1 else 0)
            put("priority", priority)
            put("updated_at_ms", now)
        }
        if (id > 0L) {
            val updated = db.update("agent_instructions", cv, "id = ?", arrayOf(id.toString()))
            if (updated > 0) return@synchronized id
        }
        // Avoid accidental exact duplicates for same scope + title
        readableDatabase.rawQuery(
            "SELECT id FROM agent_instructions WHERE scope_key = ? AND LOWER(title) = ? LIMIT 1",
            arrayOf(cleanScope, cleanTitle.lowercase())
        ).use { c ->
            if (c.moveToFirst()) {
                val existingId = c.getLong(0)
                db.update("agent_instructions", cv, "id = ?", arrayOf(existingId.toString()))
                return@synchronized existingId
            }
        }
        db.insert("agent_instructions", null, cv)
    }

    fun getAgentInstructions(enabledOnly: Boolean = false, limit: Int = 100): List<AgentInstructionRecord> = synchronized(dbLock) {
        val list = ArrayList<AgentInstructionRecord>()
        val sql = if (enabledOnly) {
            "SELECT id, scope_key, scope_label, title, instruction_text, category, enabled, priority, updated_at_ms FROM agent_instructions WHERE enabled = 1 ORDER BY priority DESC, updated_at_ms DESC LIMIT ?"
        } else {
            "SELECT id, scope_key, scope_label, title, instruction_text, category, enabled, priority, updated_at_ms FROM agent_instructions ORDER BY enabled DESC, priority DESC, updated_at_ms DESC LIMIT ?"
        }
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                list.add(
                    AgentInstructionRecord(
                        id = c.getLong(0),
                        scopeKey = c.getString(1),
                        scopeLabel = c.getString(2),
                        title = c.getString(3),
                        instructionText = c.getString(4),
                        category = c.getString(5),
                        enabled = c.getInt(6) != 0,
                        priority = c.getInt(7),
                        updatedAtMs = c.getLong(8)
                    )
                )
            }
        }
        list
    }

    fun deleteAgentInstruction(idOrQuery: String): Int = synchronized(dbLock) {
        val clean = idOrQuery.trim().removePrefix("#")
        if (clean.isEmpty()) return@synchronized 0
        val db = writableDatabase
        val idNum = clean.toLongOrNull()
        if (idNum != null && idNum > 0L) {
            return@synchronized db.delete("agent_instructions", "id = ?", arrayOf(idNum.toString()))
        }
        val lower = "%${clean.lowercase()}%"
        db.delete(
            "agent_instructions",
            "LOWER(title) LIKE ? OR LOWER(instruction_text) LIKE ? OR LOWER(scope_label) LIKE ?",
            arrayOf(lower, lower, lower)
        )
    }

    fun setAgentInstructionEnabled(idOrQuery: String, enabled: Boolean): Int = synchronized(dbLock) {
        val clean = idOrQuery.trim().removePrefix("#")
        if (clean.isEmpty()) return@synchronized 0
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("enabled", if (enabled) 1 else 0)
            put("updated_at_ms", System.currentTimeMillis())
        }
        val idNum = clean.toLongOrNull()
        if (idNum != null && idNum > 0L) {
            return@synchronized db.update("agent_instructions", cv, "id = ?", arrayOf(idNum.toString()))
        }
        val lower = "%${clean.lowercase()}%"
        db.update(
            "agent_instructions",
            cv,
            "LOWER(title) LIKE ? OR LOWER(instruction_text) LIKE ? OR LOWER(scope_label) LIKE ?",
            arrayOf(lower, lower, lower)
        )
    }

    fun upsertCustomSetting(key: String, value: String, description: String = ""): Boolean = synchronized(dbLock) {
        val cleanKey = key.trim().take(80)
        if (cleanKey.isEmpty()) return@synchronized false
        val cv = ContentValues().apply {
            put("setting_key", cleanKey)
            put("setting_value", value.trim().take(1500))
            put("description", description.trim().take(400))
            put("updated_at_ms", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("custom_settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE) != -1L
    }

    fun deleteCustomSetting(key: String): Int = synchronized(dbLock) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty()) return@synchronized 0
        writableDatabase.delete("custom_settings", "LOWER(setting_key) = ?", arrayOf(cleanKey.lowercase()))
    }

    fun getAllCustomSettings(limit: Int = 100): List<CustomSettingRecord> = synchronized(dbLock) {
        val list = ArrayList<CustomSettingRecord>()
        readableDatabase.rawQuery(
            "SELECT setting_key, setting_value, description, updated_at_ms FROM custom_settings ORDER BY updated_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    CustomSettingRecord(
                        settingKey = c.getString(0),
                        settingValue = c.getString(1),
                        description = c.getString(2),
                        updatedAtMs = c.getLong(3)
                    )
                )
            }
        }
        list
    }

    fun insertScheduledTask(
        targetJid: String,
        targetName: String,
        messageText: String,
        aiPrompt: String,
        recurrence: String,
        scheduledAtMs: Long
    ): Long = synchronized(dbLock) {
        val cleanJid = targetJid.trim()
        if (cleanJid.isEmpty()) return@synchronized -1L
        val cv = ContentValues().apply {
            put("target_jid", cleanJid)
            put("target_name", targetName.trim().ifBlank { "+${cleanJid.substringBefore('@')}" }.take(100))
            put("message_text", messageText.trim().take(2000))
            put("ai_prompt", aiPrompt.trim().take(1200))
            put("recurrence", if (recurrence.equals("daily", true)) "daily" else "once")
            put("scheduled_at_ms", scheduledAtMs)
            put("status", "pending")
            put("last_error", "")
            put("created_at_ms", System.currentTimeMillis())
            put("sent_at_ms", 0L)
        }
        writableDatabase.insert("scheduled_tasks", null, cv)
    }

    fun getScheduledTasks(statusFilter: String = "", limit: Int = 60): List<ScheduledTaskRecord> = synchronized(dbLock) {
        val list = ArrayList<ScheduledTaskRecord>()
        val sql: String
        val args: Array<String>
        if (statusFilter.isNotBlank()) {
            sql = """
                SELECT id, target_jid, target_name, message_text, ai_prompt, recurrence,
                       scheduled_at_ms, status, last_error, created_at_ms, sent_at_ms
                FROM scheduled_tasks WHERE status = ? ORDER BY scheduled_at_ms ASC LIMIT ?
            """.trimIndent()
            args = arrayOf(statusFilter, limit.toString())
        } else {
            sql = """
                SELECT id, target_jid, target_name, message_text, ai_prompt, recurrence,
                       scheduled_at_ms, status, last_error, created_at_ms, sent_at_ms
                FROM scheduled_tasks ORDER BY
                CASE WHEN status = 'pending' THEN 0 ELSE 1 END ASC,
                scheduled_at_ms ASC LIMIT ?
            """.trimIndent()
            args = arrayOf(limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ScheduledTaskRecord(
                        id = c.getLong(0),
                        targetJid = c.getString(1),
                        targetName = c.getString(2),
                        messageText = c.getString(3),
                        aiPrompt = c.getString(4),
                        recurrence = c.getString(5),
                        scheduledAtMs = c.getLong(6),
                        status = c.getString(7),
                        lastError = c.getString(8),
                        createdAtMs = c.getLong(9),
                        sentAtMs = c.getLong(10)
                    )
                )
            }
        }
        list
    }

    fun getDueScheduledTasks(nowMs: Long): List<ScheduledTaskRecord> = synchronized(dbLock) {
        val list = ArrayList<ScheduledTaskRecord>()
        readableDatabase.rawQuery(
            """
            SELECT id, target_jid, target_name, message_text, ai_prompt, recurrence,
                   scheduled_at_ms, status, last_error, created_at_ms, sent_at_ms
            FROM scheduled_tasks WHERE status = 'pending' AND scheduled_at_ms <= ?
            ORDER BY scheduled_at_ms ASC LIMIT 20
            """.trimIndent(),
            arrayOf(nowMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ScheduledTaskRecord(
                        id = c.getLong(0),
                        targetJid = c.getString(1),
                        targetName = c.getString(2),
                        messageText = c.getString(3),
                        aiPrompt = c.getString(4),
                        recurrence = c.getString(5),
                        scheduledAtMs = c.getLong(6),
                        status = c.getString(7),
                        lastError = c.getString(8),
                        createdAtMs = c.getLong(9),
                        sentAtMs = c.getLong(10)
                    )
                )
            }
        }
        list
    }

    fun getNextPendingScheduleTime(): Long = synchronized(dbLock) {
        readableDatabase.rawQuery(
            "SELECT MIN(scheduled_at_ms) FROM scheduled_tasks WHERE status = 'pending'",
            null
        ).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L
        }
    }

    fun updateScheduledTaskStatus(
        id: Long,
        status: String,
        lastError: String = "",
        sentAtMs: Long = 0L,
        nextScheduledAtMs: Long = 0L
    ) = synchronized(dbLock) {
        val cv = ContentValues().apply {
            put("status", status)
            put("last_error", lastError.take(300))
            if (sentAtMs > 0L) put("sent_at_ms", sentAtMs)
            if (nextScheduledAtMs > 0L) put("scheduled_at_ms", nextScheduledAtMs)
        }
        writableDatabase.update("scheduled_tasks", cv, "id = ?", arrayOf(id.toString()))
    }

    fun cancelScheduledTask(idOrQuery: String): Int = synchronized(dbLock) {
        val clean = idOrQuery.trim().removePrefix("#")
        if (clean.isEmpty()) return@synchronized 0
        val db = writableDatabase
        val cv = ContentValues().apply { put("status", "cancelled") }
        val idNum = clean.toLongOrNull()
        if (idNum != null && idNum > 0L) {
            return@synchronized db.update("scheduled_tasks", cv, "id = ? AND status = 'pending'", arrayOf(idNum.toString()))
        }
        val like = "%${clean.lowercase()}%"
        db.update(
            "scheduled_tasks",
            cv,
            "status = 'pending' AND (LOWER(target_name) LIKE ? OR LOWER(message_text) LIKE ? OR LOWER(target_jid) LIKE ?)",
            arrayOf(like, like, like)
        )
    }

    fun insertVaultItem(item: VaultItemRecord): Long = synchronized(dbLock) {
        val db = writableDatabase
        // Prevent flooding duplicate text items within 60 seconds
        if (item.vaultPath.isBlank() && item.summaryText.isNotBlank()) {
            val cutoff = System.currentTimeMillis() - 60_000L
            readableDatabase.rawQuery(
                "SELECT id FROM vault_items WHERE chat_jid = ? AND summary_text = ? AND created_at_ms >= ? LIMIT 1",
                arrayOf(item.chatJid, item.summaryText.take(600), cutoff.toString())
            ).use { c ->
                if (c.moveToFirst()) return@synchronized c.getLong(0)
            }
        }
        val cv = ContentValues().apply {
            put("chat_jid", item.chatJid.take(120))
            put("sender_name", item.senderName.take(100))
            put("item_type", item.itemType.ifBlank { "text" }.take(30))
            put("original_name", item.originalName.take(200))
            put("vault_path", item.vaultPath.take(400))
            put("mime_type", item.mimeType.take(120))
            put("summary_text", item.summaryText.take(800))
            put("extracted_text", item.extractedText.take(3500))
            put("is_self_chat", if (item.isSelfChat) 1 else 0)
            put("created_at_ms", if (item.createdAtMs > 0L) item.createdAtMs else System.currentTimeMillis())
        }
        db.insert("vault_items", null, cv)
    }

    fun searchVaultItems(query: String = "", limit: Int = 25): List<VaultItemRecord> = synchronized(dbLock) {
        val list = ArrayList<VaultItemRecord>()
        val cleanQ = query.trim().lowercase()
        val sql: String
        val args: Array<String>
        if (cleanQ.isBlank()) {
            sql = """
                SELECT id, chat_jid, sender_name, item_type, original_name, vault_path,
                       mime_type, summary_text, extracted_text, is_self_chat, created_at_ms
                FROM vault_items ORDER BY created_at_ms DESC, id DESC LIMIT ?
            """.trimIndent()
            args = arrayOf(limit.toString())
        } else {
            val like = "%$cleanQ%"
            sql = """
                SELECT id, chat_jid, sender_name, item_type, original_name, vault_path,
                       mime_type, summary_text, extracted_text, is_self_chat, created_at_ms
                FROM vault_items
                WHERE LOWER(original_name) LIKE ? OR LOWER(summary_text) LIKE ?
                   OR LOWER(extracted_text) LIKE ? OR LOWER(sender_name) LIKE ?
                ORDER BY created_at_ms DESC, id DESC LIMIT ?
            """.trimIndent()
            args = arrayOf(like, like, like, like, limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                list.add(
                    VaultItemRecord(
                        id = c.getLong(0),
                        chatJid = c.getString(1),
                        senderName = c.getString(2),
                        itemType = c.getString(3),
                        originalName = c.getString(4),
                        vaultPath = c.getString(5),
                        mimeType = c.getString(6),
                        summaryText = c.getString(7),
                        extractedText = c.getString(8),
                        isSelfChat = c.getInt(9) != 0,
                        createdAtMs = c.getLong(10)
                    )
                )
            }
        }
        list
    }

    fun getDbStats(): DbStats = synchronized(dbLock) {
        fun countSql(sql: String, args: Array<String>? = null): Int =
            readableDatabase.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

        val storyCutoff = System.currentTimeMillis() - 36L * 3_600_000L
        DbStats(
            totalArchiveTurns = countSql("SELECT COUNT(*) FROM chat_archive"),
            profileCount = countSql("SELECT COUNT(*) FROM contact_profiles"),
            officialCount = countSql("SELECT COUNT(*) FROM contact_profiles WHERE category IN ('official','client_business')"),
            flirtCount = countSql("SELECT COUNT(*) FROM contact_profiles WHERE category = 'flirt'"),
            publicCount = countSql("SELECT COUNT(*) FROM contact_profiles WHERE category IN ('public_friendly','debate_logic')"),
            apuCount = countSql("SELECT COUNT(*) FROM contact_profiles WHERE honorific = 'আপু'"),
            bonCount = countSql("SELECT COUNT(*) FROM contact_profiles WHERE honorific = 'বোন'"),
            savedContactCount = countSql("SELECT COUNT(*) FROM saved_contacts"),
            policyCount = countSql("SELECT COUNT(*) FROM contact_policies"),
            dialectCount = countSql("SELECT COUNT(*) FROM dialect_dictionary"),
            unresolvedNoteCount = countSql("SELECT COUNT(*) FROM inbox_notes WHERE resolved = 0"),
            skillCount = countSql("SELECT COUNT(*) FROM skills"),
            enabledSkillCount = countSql("SELECT COUNT(*) FROM skills WHERE enabled = 1"),
            storyCount = countSql("SELECT COUNT(*) FROM story_feed WHERE posted_at_ms >= ?", arrayOf(storyCutoff.toString())),
            instructionCount = countSql("SELECT COUNT(*) FROM agent_instructions WHERE enabled = 1"),
            customSettingCount = countSql("SELECT COUNT(*) FROM custom_settings"),
            pendingScheduleCount = countSql("SELECT COUNT(*) FROM scheduled_tasks WHERE status = 'pending'"),
            vaultItemCount = countSql("SELECT COUNT(*) FROM vault_items"),
            activeAgentTaskCount = countSql("SELECT COUNT(*) FROM agent_tasks WHERE status = 'running'"),
            realtimeEventCount = countSql("SELECT COUNT(*) FROM realtime_feed"),
            channelCount = countSql("SELECT COUNT(*) FROM whatsapp_channels")
        )
    }

    fun countTurnsForJids(chatJids: List<String>): Int = synchronized(dbLock) {
        val cleanJids = chatJids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanJids.isEmpty()) return@synchronized 0
        val placeholders = cleanJids.joinToString(",") { "?" }
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM chat_archive WHERE chat_jid IN ($placeholders)",
            cleanJids.toTypedArray()
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun getTurnsAfterForJids(chatJids: List<String>, afterMs: Long, limit: Int = 20): List<ChatTurn> = synchronized(dbLock) {
        val cleanJids = chatJids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanJids.isEmpty()) return@synchronized emptyList()
        val placeholders = cleanJids.joinToString(",") { "?" }
        val args = cleanJids.toTypedArray() + arrayOf(afterMs.toString(), limit.toString())
        val out = ArrayList<ChatTurn>()
        readableDatabase.rawQuery(
            """
            SELECT role, text, timestamp_ms FROM chat_archive
            WHERE chat_jid IN ($placeholders) AND timestamp_ms > ?
            ORDER BY timestamp_ms ASC, id ASC LIMIT ?
            """.trimIndent(),
            args
        ).use { c ->
            while (c.moveToNext()) {
                out.add(ChatTurn(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        out
    }

    fun insertAgentTask(
        taskType: String,
        title: String,
        targetJid: String,
        targetPhone: String,
        targetName: String,
        instructionText: String,
        etaText: String,
        progressNote: String,
        baselineMsgCount: Int,
        deadlineMs: Long,
        nextCheckAtMs: Long
    ): Long = synchronized(dbLock) {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("task_type", taskType.ifBlank { "watch_reply" }.take(40))
            put("title", title.trim().ifBlank { "Agent Background Check" }.take(160))
            put("target_jid", targetJid.trim().take(120))
            put("target_phone", targetPhone.trim().take(32))
            put("target_name", targetName.trim().take(100))
            put("instruction_text", instructionText.trim().take(1200))
            put("status", "running")
            put("eta_text", etaText.trim().take(120))
            put("progress_note", progressNote.trim().take(500))
            put("result_summary", "")
            put("baseline_msg_count", baselineMsgCount)
            put("created_at_ms", now)
            put("deadline_ms", deadlineMs)
            put("next_check_at_ms", nextCheckAtMs)
            put("last_checked_at_ms", now)
            put("completed_at_ms", 0L)
            put("notified_owner", 0)
        }
        writableDatabase.insert("agent_tasks", null, cv)
    }

    private fun readAgentTaskCursor(c: android.database.Cursor): AgentTaskRecord = AgentTaskRecord(
        id = c.getLong(0),
        taskType = c.getString(1),
        title = c.getString(2),
        targetJid = c.getString(3),
        targetPhone = c.getString(4),
        targetName = c.getString(5),
        instructionText = c.getString(6),
        status = c.getString(7),
        etaText = c.getString(8),
        progressNote = c.getString(9),
        resultSummary = c.getString(10),
        baselineMsgCount = c.getInt(11),
        createdAtMs = c.getLong(12),
        deadlineMs = c.getLong(13),
        nextCheckAtMs = c.getLong(14),
        lastCheckedAtMs = c.getLong(15),
        completedAtMs = c.getLong(16),
        notifiedOwner = c.getInt(17) != 0
    )

    fun getActiveAgentTasks(limit: Int = 30): List<AgentTaskRecord> = synchronized(dbLock) {
        val list = ArrayList<AgentTaskRecord>()
        readableDatabase.rawQuery(
            """
            SELECT id, task_type, title, target_jid, target_phone, target_name, instruction_text,
                   status, eta_text, progress_note, result_summary, baseline_msg_count,
                   created_at_ms, deadline_ms, next_check_at_ms, last_checked_at_ms, completed_at_ms, notified_owner
            FROM agent_tasks WHERE status = 'running'
            ORDER BY next_check_at_ms ASC, id ASC LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c -> while (c.moveToNext()) list.add(readAgentTaskCursor(c)) }
        list
    }

    fun getAllAgentTasks(limit: Int = 30): List<AgentTaskRecord> = synchronized(dbLock) {
        val list = ArrayList<AgentTaskRecord>()
        readableDatabase.rawQuery(
            """
            SELECT id, task_type, title, target_jid, target_phone, target_name, instruction_text,
                   status, eta_text, progress_note, result_summary, baseline_msg_count,
                   created_at_ms, deadline_ms, next_check_at_ms, last_checked_at_ms, completed_at_ms, notified_owner
            FROM agent_tasks
            ORDER BY CASE WHEN status = 'running' THEN 0 ELSE 1 END ASC, id DESC LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c -> while (c.moveToNext()) list.add(readAgentTaskCursor(c)) }
        list
    }

    fun getDueAgentTasks(nowMs: Long): List<AgentTaskRecord> = synchronized(dbLock) {
        val list = ArrayList<AgentTaskRecord>()
        readableDatabase.rawQuery(
            """
            SELECT id, task_type, title, target_jid, target_phone, target_name, instruction_text,
                   status, eta_text, progress_note, result_summary, baseline_msg_count,
                   created_at_ms, deadline_ms, next_check_at_ms, last_checked_at_ms, completed_at_ms, notified_owner
            FROM agent_tasks WHERE status = 'running' AND next_check_at_ms <= ?
            ORDER BY next_check_at_ms ASC, id ASC LIMIT 20
            """.trimIndent(),
            arrayOf(nowMs.toString())
        ).use { c -> while (c.moveToNext()) list.add(readAgentTaskCursor(c)) }
        list
    }

    fun findMatchingActiveWatchesForChat(chatJids: List<String>, phoneKey: String): List<AgentTaskRecord> = synchronized(dbLock) {
        val active = getActiveAgentTasks(40)
        val cleanPhone = phoneKey.filter { it.isDigit() }.takeLast(10)
        val jidSet = chatJids.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        active.filter { t ->
            val tPhone = t.targetPhone.filter { it.isDigit() }.takeLast(10)
            val tJid = t.targetJid.trim().lowercase()
            (tJid.isNotBlank() && tJid in jidSet) ||
                (cleanPhone.length >= 7 && tPhone == cleanPhone) ||
                (cleanPhone.length >= 7 && tJid.contains(cleanPhone))
        }
    }

    fun updateAgentTaskProgress(
        id: Long,
        status: String,
        progressNote: String,
        resultSummary: String,
        nextCheckAtMs: Long,
        lastCheckedAtMs: Long,
        completedAtMs: Long = 0L,
        notifiedOwner: Boolean = false
    ) = synchronized(dbLock) {
        val cv = ContentValues().apply {
            put("status", status)
            put("progress_note", progressNote.take(500))
            if (resultSummary.isNotBlank()) put("result_summary", resultSummary.take(1500))
            put("next_check_at_ms", nextCheckAtMs)
            put("last_checked_at_ms", lastCheckedAtMs)
            if (completedAtMs > 0L) put("completed_at_ms", completedAtMs)
            if (notifiedOwner) put("notified_owner", 1)
        }
        writableDatabase.update("agent_tasks", cv, "id = ?", arrayOf(id.toString()))
    }

    fun cancelAgentTask(idOrQuery: String): Int = synchronized(dbLock) {
        val clean = idOrQuery.trim().removePrefix("#").removePrefix("T").removePrefix("t")
        if (clean.isEmpty()) return@synchronized 0
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("status", "cancelled")
            put("progress_note", "Cancelled by owner")
            put("completed_at_ms", now)
        }
        val idNum = clean.toLongOrNull()
        if (idNum != null && idNum > 0L) {
            return@synchronized db.update("agent_tasks", cv, "id = ? AND status = 'running'", arrayOf(idNum.toString()))
        }
        val like = "%${clean.lowercase()}%"
        db.update(
            "agent_tasks",
            cv,
            "status = 'running' AND (LOWER(target_name) LIKE ? OR LOWER(target_phone) LIKE ? OR LOWER(title) LIKE ?)",
            arrayOf(like, like, like)
        )
    }

    fun insertHistoryBatch(
        contacts: List<SavedContact>,
        turns: List<HistoryTurnInput>
    ): Pair<Int, Int> = synchronized(dbLock) {
        if (contacts.isEmpty() && turns.isEmpty()) return@synchronized 0 to 0
        val db = writableDatabase
        var contactsInserted = 0
        var turnsInserted = 0
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            for (c in contacts) {
                if (c.phoneKey.isBlank() || c.jid.isBlank()) continue
                val existing = db.rawQuery(
                    "SELECT name, last_seen_ms FROM saved_contacts WHERE phone_key = ? LIMIT 1",
                    arrayOf(c.phoneKey)
                ).use { cur ->
                    if (cur.moveToFirst()) (cur.getString(0) ?: "") to cur.getLong(1) else null
                }
                val cleanName = c.name.trim()
                val chosenName = when {
                    cleanName.isNotBlank() && cleanName != "Friend" && !cleanName.startsWith("+") -> cleanName
                    existing != null && existing.first.isNotBlank() && !existing.first.startsWith("+") -> existing.first
                    cleanName.isNotBlank() -> cleanName
                    else -> "+${c.phoneKey}"
                }
                val cv = ContentValues().apply {
                    put("phone_key", c.phoneKey)
                    put("jid", c.jid)
                    put("name", chosenName.take(80))
                    put("last_seen_ms", maxOf(now, existing?.second ?: 0L))
                }
                db.insertWithOnConflict("saved_contacts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                if (existing == null) contactsInserted++
            }
            for (t in turns) {
                val clean = t.text.trim().take(2000)
                if (t.chatJid.isBlank() || clean.isEmpty()) continue
                val cleanRole = when (t.role) {
                    "assistant" -> "assistant"
                    "owner" -> "owner"
                    else -> "user"
                }
                val ts = if (t.timestampMs > 0L) t.timestampMs else now
                val bucketSec = ts / 2_000L
                val dedupe = "${t.chatJid}|$cleanRole|${clean.take(160)}|$bucketSec"
                val cv = ContentValues().apply {
                    put("chat_jid", t.chatJid)
                    put("role", cleanRole)
                    put("text", clean)
                    put("timestamp_ms", ts)
                    put("dedupe_key", dedupe)
                }
                val rowId = db.insertWithOnConflict("chat_archive", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                if (rowId != -1L) turnsInserted++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        contactsInserted to turnsInserted
    }

    fun getOwnerStyleSamples(
        chatJid: String,
        maxChatTurns: Int = 45,
        maxGlobalTurns: Int = 60
    ): Pair<List<ChatTurn>, List<ChatTurn>> = synchronized(dbLock) {
        val chatList = ArrayList<ChatTurn>()
        if (chatJid.isNotBlank()) {
            readableDatabase.rawQuery(
                "SELECT role, text, timestamp_ms FROM chat_archive WHERE chat_jid = ? AND role = 'owner' ORDER BY timestamp_ms DESC, id DESC LIMIT ?",
                arrayOf(chatJid, maxChatTurns.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    chatList.add(ChatTurn(c.getString(0), c.getString(1), c.getLong(2)))
                }
            }
            chatList.reverse()
        }
        val globalList = ArrayList<ChatTurn>()
        readableDatabase.rawQuery(
            "SELECT role, text, timestamp_ms FROM chat_archive WHERE role = 'owner' AND chat_jid != 'SELF_COPILOT' ORDER BY timestamp_ms DESC, id DESC LIMIT ?",
            arrayOf(maxGlobalTurns.toString())
        ).use { c ->
            while (c.moveToNext()) {
                globalList.add(ChatTurn(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        globalList.reverse()
        chatList to globalList
    }

    fun insertRealtimeFeed(
        dedupeKey: String,
        sourceType: String,
        chatJid: String,
        sourceTitle: String,
        senderName: String,
        mediaKind: String,
        contentText: String,
        aiSummary: String = "",
        eventAtMs: Long = System.currentTimeMillis()
    ) = synchronized(dbLock) {
        val cleanType = sourceType.trim().lowercase().ifBlank { "dm" }
        val cleanContent = contentText.trim().take(1800)
        val cleanSummary = aiSummary.trim().take(1000)
        if (chatJid.isBlank() || (cleanContent.isBlank() && cleanSummary.isBlank())) return@synchronized
        val ts = if (eventAtMs > 0L) eventAtMs else System.currentTimeMillis()
        val key = dedupeKey.trim().ifBlank {
            "$cleanType|$chatJid|${ts / 2_000L}|${cleanContent.take(80)}"
        }.take(200)
        val cv = ContentValues().apply {
            put("dedupe_key", key)
            put("source_type", cleanType)
            put("chat_jid", chatJid.trim().take(140))
            put("source_title", sourceTitle.trim().ifBlank { senderName.trim() }.take(140))
            put("sender_name", senderName.trim().take(120))
            put("media_kind", mediaKind.trim().ifBlank { "text" }.take(32))
            put("content_text", cleanContent)
            put("ai_summary", cleanSummary)
            put("event_at_ms", ts)
        }
        val db = writableDatabase
        db.insertWithOnConflict("realtime_feed", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        db.execSQL(
            "DELETE FROM realtime_feed WHERE id NOT IN (SELECT id FROM realtime_feed ORDER BY event_at_ms DESC, id DESC LIMIT 600)"
        )
    }

    private fun readRealtimeCursor(c: android.database.Cursor): RealtimeFeedRecord = RealtimeFeedRecord(
        id = c.getLong(0),
        dedupeKey = c.getString(1) ?: "",
        sourceType = c.getString(2),
        chatJid = c.getString(3),
        sourceTitle = c.getString(4),
        senderName = c.getString(5),
        mediaKind = c.getString(6),
        contentText = c.getString(7),
        aiSummary = c.getString(8),
        eventAtMs = c.getLong(9)
    )

    fun getRecentRealtimeFeed(
        sourceType: String = "",
        limit: Int = 40,
        sinceHours: Int = 72
    ): List<RealtimeFeedRecord> = synchronized(dbLock) {
        val list = ArrayList<RealtimeFeedRecord>()
        val cleanType = sourceType.trim().lowercase()
        val cutoffMs = if (sinceHours > 0) System.currentTimeMillis() - sinceHours.toLong() * 3_600_000L else 0L
        val sql: String
        val args: Array<String>
        if (cleanType.isNotBlank() && cleanType != "all") {
            sql = """
                SELECT id, dedupe_key, source_type, chat_jid, source_title, sender_name, media_kind, content_text, ai_summary, event_at_ms
                FROM realtime_feed
                WHERE source_type = ? AND event_at_ms >= ?
                ORDER BY event_at_ms DESC, id DESC LIMIT ?
            """.trimIndent()
            args = arrayOf(cleanType, cutoffMs.toString(), limit.toString())
        } else {
            sql = """
                SELECT id, dedupe_key, source_type, chat_jid, source_title, sender_name, media_kind, content_text, ai_summary, event_at_ms
                FROM realtime_feed
                WHERE event_at_ms >= ?
                ORDER BY event_at_ms DESC, id DESC LIMIT ?
            """.trimIndent()
            args = arrayOf(cutoffMs.toString(), limit.toString())
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) list.add(readRealtimeCursor(c))
        }
        list
    }

    fun searchRealtimeFeed(query: String, limit: Int = 20): List<RealtimeFeedRecord> = synchronized(dbLock) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return@synchronized getRecentRealtimeFeed("", limit, 72)
        val tokens = q.split(Regex("""[\s,.?!;:'"()]+""")).map { it.trim() }.filter { it.length >= 2 }.take(4)
        if (tokens.isEmpty()) return@synchronized getRecentRealtimeFeed("", limit, 72)
        val whereClauses = tokens.joinToString(" OR ") {
            "(LOWER(source_title) LIKE ? OR LOWER(sender_name) LIKE ? OR LOWER(content_text) LIKE ? OR LOWER(ai_summary) LIKE ?)"
        }
        val args = ArrayList<String>(tokens.size * 4 + 1)
        for (t in tokens) {
            val like = "%$t%"
            args.add(like); args.add(like); args.add(like); args.add(like)
        }
        args.add(limit.toString())
        val list = ArrayList<RealtimeFeedRecord>()
        readableDatabase.rawQuery(
            """
            SELECT id, dedupe_key, source_type, chat_jid, source_title, sender_name, media_kind, content_text, ai_summary, event_at_ms
            FROM realtime_feed
            WHERE $whereClauses
            ORDER BY event_at_ms DESC, id DESC LIMIT ?
            """.trimIndent(),
            args.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) list.add(readRealtimeCursor(c))
        }
        list
    }

    fun upsertWhatsappChannel(ch: WhatsappChannelRecord) = synchronized(dbLock) {
        if (ch.jid.isBlank()) return@synchronized
        val cv = ContentValues().apply {
            put("jid", ch.jid.trim().take(140))
            put("name", ch.name.trim().ifBlank { ch.jid.substringBefore('@') }.take(140))
            put("subscriber_count", ch.subscriberCount)
            put("description", ch.description.trim().take(600))
            put("updated_at_ms", if (ch.updatedAtMs > 0L) ch.updatedAtMs else System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("whatsapp_channels", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun upsertWhatsappChannels(list: List<WhatsappChannelRecord>) = synchronized(dbLock) {
        if (list.isEmpty()) return@synchronized
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            for (ch in list) {
                if (ch.jid.isBlank()) continue
                val cv = ContentValues().apply {
                    put("jid", ch.jid.trim().take(140))
                    put("name", ch.name.trim().ifBlank { ch.jid.substringBefore('@') }.take(140))
                    put("subscriber_count", ch.subscriberCount)
                    put("description", ch.description.trim().take(600))
                    put("updated_at_ms", if (ch.updatedAtMs > 0L) ch.updatedAtMs else now)
                }
                db.insertWithOnConflict("whatsapp_channels", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getWhatsappChannels(limit: Int = 50): List<WhatsappChannelRecord> = synchronized(dbLock) {
        val list = ArrayList<WhatsappChannelRecord>()
        readableDatabase.rawQuery(
            "SELECT jid, name, subscriber_count, description, updated_at_ms FROM whatsapp_channels ORDER BY updated_at_ms DESC, name ASC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    WhatsappChannelRecord(
                        jid = c.getString(0),
                        name = c.getString(1),
                        subscriberCount = c.getInt(2),
                        description = c.getString(3),
                        updatedAtMs = c.getLong(4)
                    )
                )
            }
        }
        list
    }

    companion object {
        private const val DB_NAME = "wanexus_brain.db"
        private const val DB_VERSION = 7
    }
}
