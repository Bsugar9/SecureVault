package com.example.securedb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable, master-password protected backup of the vault contents.
 *
 * The file is a self-contained container:
 *
 *     "SVLTBK01" | kdfId (1) | iterations (4) | salt (16) | iv (12) | AES-GCM ciphertext + tag
 *
 * The AES-256 key is derived from the master password with PBKDF2 and a random salt, so a
 * backup can only be read back with the exact password it was created with. The GCM tag
 * authenticates the whole payload, which means a wrong password fails cleanly instead of
 * producing garbage.
 */
object VaultBackup {

    private val MAGIC = "SVLTBK01".toByteArray(Charsets.US_ASCII)
    private const val KDF_SHA1 = 1
    private const val KDF_SHA256 = 2
    private const val ITERATIONS = 120_000
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val FORMAT_VERSION = 1
    private const val OVERHEAD = 8 + 1 + 4 + SALT_LEN + IV_LEN + 16

    private val random = SecureRandom()

    /** The password does not open this backup. */
    class WrongPasswordException : Exception("Incorrect master password")

    /** The selected file is not a Secure Vault backup, or it is damaged. */
    class InvalidBackupException(message: String) : Exception(message)

    data class ExportSummary(val categories: Int, val entries: Int)

    data class ImportSummary(val addedCategories: Int, val addedEntries: Int, val skippedEntries: Int)

    /**
     * Writes every category and entry to [output], encrypted with [masterPassword].
     */
    fun export(context: Context, masterPassword: String, output: OutputStream): ExportSummary {
        val root = JSONObject()
        root.put("version", FORMAT_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        val categoriesArray = JSONArray()
        var entryCount = 0
        val dbPass = masterPassword.toByteArray()
        val helper = DatabaseHelper(context, dbPass)
        try {
            for (category in helper.getAllCategories("name ASC")) {
                val categoryObject = JSONObject()
                categoryObject.put("name", category.name)

                val entriesArray = JSONArray()
                for (entry in helper.getEntriesForCategory(category.id, "title ASC")) {
                    entriesArray.put(JSONObject().apply {
                        put("title", entry.title)
                        put("value", entry.password)
                        put("icon", entry.iconId)
                    })
                    entryCount++
                }
                categoryObject.put("entries", entriesArray)
                categoriesArray.put(categoryObject)
            }
        } finally {
            helper.close()
            SecurityUtils.clear(dbPass)
        }
        root.put("categories", categoriesArray)

        val salt = newSalt()
        val iv = newIv()
        val kdfId = preferredKdf()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(masterPassword, salt, ITERATIONS, kdfId), GCMParameterSpec(TAG_BITS, iv))
        val cipherText = cipher.doFinal(root.toString().toByteArray(Charsets.UTF_8))

        output.write(MAGIC)
        output.write(kdfId and 0xFF)
        output.write(intToBytes(ITERATIONS))
        output.write(salt)
        output.write(iv)
        output.write(cipherText)
        output.flush()

        return ExportSummary(categoriesArray.length(), entryCount)
    }

    /**
     * Decrypts [input] with [masterPassword] and merges it into the vault.
     *
     * Categories are matched by name, and an entry whose title already exists in that
     * category is skipped, so importing the same backup twice does not duplicate anything.
     */
    fun import(context: Context, masterPassword: String, input: InputStream): ImportSummary {
        val data = input.readBytes()
        if (data.size < OVERHEAD) throw InvalidBackupException("This file is not a Secure Vault backup.")
        if (!data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw InvalidBackupException("This file is not a Secure Vault backup.")
        }

        var offset = MAGIC.size
        val kdfId = data[offset].toInt() and 0xFF
        offset += 1
        val iterations = bytesToInt(data, offset)
        offset += 4
        if (iterations <= 0 || iterations > 5_000_000) throw InvalidBackupException("This backup header is damaged.")
        val salt = data.copyOfRange(offset, offset + SALT_LEN)
        offset += SALT_LEN
        val iv = data.copyOfRange(offset, offset + IV_LEN)
        offset += IV_LEN
        val cipherText = data.copyOfRange(offset, data.size)

        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(masterPassword, salt, iterations, kdfId), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(cipherText)
        } catch (e: AEADBadTagException) {
            throw WrongPasswordException()
        } catch (e: Exception) {
            throw WrongPasswordException()
        }

        val root = try {
            JSONObject(String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            throw InvalidBackupException("This backup could not be read.")
        }

        val categoriesArray = root.optJSONArray("categories") ?: JSONArray()
        var addedCategories = 0
        var addedEntries = 0
        var skippedEntries = 0

        val dbPass = masterPassword.toByteArray()
        val helper = DatabaseHelper(context, dbPass)
        try {
            val categoryIds = helper.getAllCategories("name ASC").associate { it.name to it.id }.toMutableMap()
            val knownTitles = mutableMapOf<Int, MutableSet<String>>()

            for (i in 0 until categoriesArray.length()) {
                val categoryObject = categoriesArray.optJSONObject(i) ?: continue
                val name = categoryObject.optString("name").trim()
                if (name.isEmpty()) continue

                val knownBefore = categoryIds.size
                val categoryId = ensureCategoryId(helper, name, categoryIds) ?: continue
                if (categoryIds.size > knownBefore) addedCategories++

                val titles = knownTitles.getOrPut(categoryId) {
                    helper.getEntriesForCategory(categoryId, "title ASC").map { it.title }.toMutableSet()
                }

                val entriesArray = categoryObject.optJSONArray("entries") ?: continue
                for (j in 0 until entriesArray.length()) {
                    val entry = entriesArray.optJSONObject(j) ?: continue
                    val title = entry.optString("title")
                    val value = entry.optString("value")
                    if (title.isEmpty() && value.isEmpty()) continue
                    if (!titles.add(title)) {
                        skippedEntries++
                        continue
                    }
                    helper.addEntry(categoryId, title, value, entry.optInt("icon", 0))
                    addedEntries++
                }
            }
        } finally {
            helper.close()
            SecurityUtils.clear(dbPass)
        }

        return ImportSummary(addedCategories, addedEntries, skippedEntries)
    }

    /**
     * Returns the row id of [name], creating the category when it is not there yet.
     */
    private fun ensureCategoryId(helper: DatabaseHelper, name: String, cache: MutableMap<String, Int>): Int? {
        cache[name]?.let { return it }
        helper.addCategory(name)
        // addCategory does not return the new row id, so re-read the table.
        val created = helper.getAllCategories("name ASC").firstOrNull { it.name == name }?.id ?: return null
        cache[name] = created
        return created
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int, kdfId: Int): SecretKeySpec {
        val algorithm = if (kdfId == KDF_SHA256) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance(algorithm)
            return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun preferredKdf(): Int = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        KDF_SHA256
    } catch (e: Exception) {
        KDF_SHA1
    }

    private fun newSalt(): ByteArray = ByteArray(SALT_LEN).also { random.nextBytes(it) }

    private fun newIv(): ByteArray = ByteArray(IV_LEN).also { random.nextBytes(it) }

    private fun intToBytes(value: Int) = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte()
    )

    private fun bytesToInt(data: ByteArray, offset: Int) =
        ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
}
