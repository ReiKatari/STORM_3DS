package com.storm3ds.emulator.sgw

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

object SgwInstalledIndexStore {

    private const val INDEX_FILE_NAME = "sgw_3ds_installed_index.json"
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }
    private val lock = Any()

    fun getAll(context: Context): List<SgwInstalledRecord> {
        synchronized(lock) {
            return readListLocked(context)
        }
    }

    fun findForRom(context: Context, romUri: String, fileName: String): SgwInstalledRecord? {
        synchronized(lock) {
            val all = readListLocked(context)
            return all.firstOrNull { it.romUri == romUri }
                ?: all.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
        }
    }

    fun upsert(context: Context, record: SgwInstalledRecord, previousRomUri: String? = null) {
        synchronized(lock) {
            val filtered = readListLocked(context).filterNot {
                it.romUri == record.romUri ||
                    (!previousRomUri.isNullOrBlank() && it.romUri == previousRomUri) ||
                    it.fileName.equals(record.fileName, ignoreCase = true)
            }.toMutableList()
            filtered.add(record)
            writeListLocked(context, filtered)
        }
    }

    fun removeByUri(context: Context, romUri: String) {
        synchronized(lock) {
            val filtered = readListLocked(context).filterNot { it.romUri == romUri }
            writeListLocked(context, filtered)
        }
    }

    private fun readListLocked(context: Context): List<SgwInstalledRecord> {
        val file = File(context.applicationContext.filesDir, INDEX_FILE_NAME)
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<SgwInstalledRecord>>(file.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    private fun writeListLocked(context: Context, records: List<SgwInstalledRecord>) {
        val file = File(context.applicationContext.filesDir, INDEX_FILE_NAME)
        runCatching {
            file.writeText(json.encodeToString(records), Charsets.UTF_8)
        }
    }
}
