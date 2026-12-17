package com.fityatra.app.physique

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What the check kept for one photo angle. */
data class ViewMeta(val measures: Map<String, Double>, val faceRedacted: Boolean)

/** One aesthetic check: up to three photos, their measurements and the areas the user marked. */
data class PhysiqueCheck(
    val id: Long,
    val createdAt: Long,
    val views: Map<PhysiqueView, ViewMeta>,
    val selfFlags: Set<Zone> = emptySet()
) {
    val measures: Map<PhysiqueView, Map<String, Double>> get() = views.mapValues { it.value.measures }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("createdAt", createdAt)
        put("views", JSONObject().apply {
            views.forEach { (v, m) ->
                put(v.name, JSONObject().apply {
                    put("faceRedacted", m.faceRedacted)
                    put("measures", JSONObject().apply { m.measures.forEach { (k, d) -> if (d.isFinite()) put(k, d) } })
                })
            }
        })
        put("selfFlags", JSONArray(selfFlags.map { it.name }))
    }

    companion object {
        fun fromJson(o: JSONObject): PhysiqueCheck {
            val views = mutableMapOf<PhysiqueView, ViewMeta>()
            val vs = o.optJSONObject("views") ?: JSONObject()
            vs.keys().forEach { k ->
                val view = PhysiqueView.from(k) ?: return@forEach
                val vo = vs.getJSONObject(k)
                val mo = vo.optJSONObject("measures") ?: JSONObject()
                views[view] = ViewMeta(mo.keys().asSequence().associateWith { mo.getDouble(it) }, vo.optBoolean("faceRedacted"))
            }
            val flags = o.optJSONArray("selfFlags")?.let { a -> (0 until a.length()).mapNotNull { Zone.from(a.getString(it)) }.toSet() } ?: emptySet()
            return PhysiqueCheck(o.getLong("id"), o.getLong("createdAt"), views, flags)
        }
    }
}

/**
 * Keeps physique photos private: everything lives in app-private storage under `physique/`,
 * encrypted with a key held in the Android Keystore, and is excluded from Android backups
 * (see res/xml/backup_rules.xml) and from FitYatra's own export. Nothing here is ever uploaded.
 */
class PhysiqueStore(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "physique").apply { mkdirs() }
    private val prefs = app.getSharedPreferences("physique", Context.MODE_PRIVATE)
    private val masterKey by lazy { MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build() }

    // ---------- Consent ----------

    val hasConsent: Boolean get() = prefs.getInt("consentVersion", 0) >= CONSENT_VERSION

    fun grantConsent() = prefs.edit().putInt("consentVersion", CONSENT_VERSION).putLong("consentAt", System.currentTimeMillis()).apply()

    /** Withdraws consent and deletes every photo and check. */
    fun withdrawConsent() {
        deleteAll()
        prefs.edit().clear().apply()
    }

    // ---------- Checks ----------

    private fun dir(id: Long) = File(root, id.toString())

    fun list(): List<PhysiqueCheck> = root.listFiles { f -> f.isDirectory }.orEmpty()
        .mapNotNull { d -> runCatching { load(d.name.toLong()) }.getOrNull() }
        .sortedByDescending { it.createdAt }

    fun load(id: Long): PhysiqueCheck? {
        val f = File(dir(id), "check.json.enc")
        if (!f.exists()) return null
        return PhysiqueCheck.fromJson(JSONObject(String(read(f))))
    }

    fun save(check: PhysiqueCheck) {
        write(File(dir(check.id).apply { mkdirs() }, "check.json.enc"), check.toJson().toString().toByteArray())
    }

    fun savePhoto(id: Long, view: PhysiqueView, bmp: Bitmap) {
        val bytes = java.io.ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it); it.toByteArray() }
        write(File(dir(id).apply { mkdirs() }, photoName(view)), bytes)
    }

    fun loadPhoto(id: Long, view: PhysiqueView): Bitmap? {
        val f = File(dir(id), photoName(view))
        if (!f.exists()) return null
        return runCatching { read(f).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
    }

    fun delete(id: Long) { dir(id).deleteRecursively() }

    fun deleteAll() { root.listFiles().orEmpty().forEach { it.deleteRecursively() } }

    fun sizeBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun photoName(v: PhysiqueView) = "${v.name.lowercase()}.jpg.enc"

    private fun encrypted(f: File) = EncryptedFile.Builder(app, f, masterKey, EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB).build()

    private fun write(f: File, bytes: ByteArray) {
        if (f.exists()) f.delete() // EncryptedFile refuses to overwrite
        encrypted(f).openFileOutput().use { it.write(bytes) }
    }

    private fun read(f: File): ByteArray = encrypted(f).openFileInput().use { it.readBytes() }

    companion object { const val CONSENT_VERSION = 1 }
}
