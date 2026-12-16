package com.fityatra.app.pose

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A camera frame kept at a rep's key moment, with the pose seen in it. */
data class KeyShot(val bitmap: Bitmap, val frame: PoseFrame, val size: FrameSize, val mirrored: Boolean)

/** One saved snapshot, as listed in a form result's snapshots.json. */
data class SnapshotEntry(
    val file: String,
    /** "deviation" or "reference" (the cleanest rep of the set). */
    val kind: String,
    val code: String,
    val title: String,
    val fix: String,
    val rep: Int,
    val keyFrame: String,
    val metric: String,
    val measured: String,
    val target: String,
    val off: String,
    /** Reference snapshot of the cleanest rep at the same moment, if the set had one. */
    val referenceFile: String?,
    val referenceMeasured: String?
)

/** Saves and loads the annotated form snapshots of a result, under `form_snapshots/<analysisId>/`. */
class FormSnapshotStore(private val root: File) {
    fun dir(id: Long) = File(root, id.toString())

    fun save(
        id: Long,
        deviations: List<Pair<Deviation, KeyShot>>,
        reference: Map<KeyFrame, KeyShot>,
        referenceRep: Int?
    ): List<SnapshotEntry> {
        val d = dir(id).apply { mkdirs() }
        val entries = mutableListOf<SnapshotEntry>()
        val refFiles = mutableMapOf<KeyFrame, String>()
        reference.forEach { (key, shot) ->
            val name = "reference_${key.name.lowercase()}.jpg"
            write(File(d, name), SnapshotRenderer.render(shot, null, "Rep $referenceRep · your cleanest rep"))
            refFiles[key] = name
        }
        deviations.forEachIndexed { i, (dev, shot) ->
            val name = "deviation_${i + 1}_${dev.issue.code}.jpg"
            write(File(d, name), SnapshotRenderer.render(shot, dev,
                "Rep ${dev.rep} · ${dev.metric} ${dev.measuredText()} (target ${dev.targetText})"))
            val ref = reference[dev.keyFrame]
            entries += SnapshotEntry(
                name, "deviation", dev.issue.code, dev.issue.title, dev.issue.fix, dev.rep, dev.keyFrame.name, dev.metric,
                dev.measuredText(), dev.targetText, dev.offText(), refFiles[dev.keyFrame],
                ref?.let { PoseMath.ghostValue(dev, it.frame)?.let { v -> fmtValue(v, dev.unit) } }
            )
        }
        if (entries.isEmpty() && refFiles.isNotEmpty()) {
            refFiles.forEach { (key, name) ->
                entries += SnapshotEntry(name, "reference", "", "Clean rep", "", referenceRep ?: 0, key.name, "", "", "", "", null, null)
            }
        }
        File(d, "snapshots.json").writeText(JSONArray(entries.map { it.toJson() }).toString())
        return entries
    }

    fun load(id: Long): List<SnapshotEntry> {
        val f = File(dir(id), "snapshots.json")
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { arr.getJSONObject(it).toEntry() }
        }.getOrDefault(emptyList())
    }

    fun file(id: Long, name: String) = File(dir(id), name)

    fun delete(id: Long) { dir(id).deleteRecursively() }

    fun sizeBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun write(f: File, bmp: Bitmap) = f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }

    private fun SnapshotEntry.toJson() = JSONObject().apply {
        put("file", file); put("kind", kind); put("code", code); put("title", title); put("fix", fix); put("rep", rep)
        put("keyFrame", keyFrame); put("metric", metric); put("measured", measured); put("target", target); put("off", off)
        referenceFile?.let { put("referenceFile", it) }
        referenceMeasured?.let { put("referenceMeasured", it) }
    }

    private fun JSONObject.toEntry() = SnapshotEntry(
        getString("file"), getString("kind"), optString("code"), optString("title"), optString("fix"), optInt("rep"),
        optString("keyFrame"), optString("metric"), optString("measured"), optString("target"), optString("off"),
        optString("referenceFile").ifBlank { null }, optString("referenceMeasured").ifBlank { null }
    )

    companion object {
        fun decode(f: File): Bitmap? = if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    }
}

/** Draws the skeleton, the deviating body parts, a target "ghost" and a caption on a snapshot. */
object SnapshotRenderer {
    private const val GREEN = 0xFF00E676.toInt()
    private const val RED = 0xFFFF3D00.toInt()
    private const val TARGET = 0xFF40C4FF.toInt()

    fun render(shot: KeyShot, dev: Deviation?, caption: String): Bitmap {
        val src = shot.bitmap
        val bmp = if (shot.mirrored) Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { preScale(-1f, 1f) }, true)
            .copy(Bitmap.Config.ARGB_8888, true) else src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(bmp)
        val k = bmp.width.toFloat() / shot.size.width
        val w = bmp.width.toFloat()
        fun map(p: P) = (if (shot.mirrored) w - p.x * k else p.x * k) to p.y * k
        val stroke = (bmp.width / 90f).coerceAtLeast(3f)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
        val bad = dev?.joints?.toSet() ?: emptySet()
        skeletonBones.forEach { (a, b) ->
            val pa = shot.frame.visible(a) ?: return@forEach
            val pb = shot.frame.visible(b) ?: return@forEach
            line.color = if (a in bad && b in bad) RED else GREEN
            line.strokeWidth = if (a in bad && b in bad) stroke * 1.6f else stroke
            val (x1, y1) = map(pa); val (x2, y2) = map(pb)
            c.drawLine(x1, y1, x2, y2, line)
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        shot.frame.points.forEach { (jt, p) ->
            if (p.visibility < 0.5f) return@forEach
            dot.color = if (jt in bad) RED else 0xFFFFFFFF.toInt()
            val (x, y) = map(p)
            c.drawCircle(x, y, if (jt in bad) stroke * 1.6f else stroke, dot)
        }
        dev?.ghost?.let { ghost -> drawGhost(c, shot, ghost, ::map, stroke) }
        drawCaption(c, bmp, caption, dev?.let { if (it.ghost != null) "Red: you · Dashed blue: target position" else "Red: body parts off target" })
        return bmp
    }

    private fun drawGhost(c: Canvas, shot: KeyShot, ghost: Ghost, map: (P) -> Pair<Float, Float>, stroke: Float) {
        val f = shot.frame
        val (from, to) = when (ghost) {
            is Ghost.Angle -> {
                val a = f.visible(ghost.a) ?: return; val b = f.visible(ghost.b) ?: return; val cc = f.visible(ghost.c) ?: return
                b to PoseMath.targetForAngle(a, b, cc, ghost.target)
            }
            is Ghost.Lean -> {
                val lo = f.visible(ghost.lower) ?: return; val up = f.visible(ghost.upper) ?: return
                lo to PoseMath.targetForLean(lo, up, ghost.target)
            }
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TARGET; strokeWidth = stroke * 1.4f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
            pathEffect = DashPathEffect(floatArrayOf(stroke * 3, stroke * 2), 0f)
        }
        val (x1, y1) = map(from); val (x2, y2) = map(to)
        c.drawLine(x1, y1, x2, y2, p)
        c.drawCircle(x2, y2, stroke * 1.8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TARGET })
    }

    private fun drawCaption(c: Canvas, bmp: Bitmap, caption: String, legend: String?) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = bmp.width / 24f; isFakeBoldText = true }
        val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE0E0E0.toInt(); textSize = bmp.width / 30f }
        val pad = bmp.width / 40f
        val h = text.textSize + pad * 2 + (if (legend != null) small.textSize + pad / 2 else 0f)
        c.drawRect(RectF(0f, bmp.height - h, bmp.width.toFloat(), bmp.height.toFloat()), Paint().apply { color = 0xAA000000.toInt() })
        c.drawText(ellipsize(caption, text, bmp.width - pad * 2), pad, bmp.height - h + pad + text.textSize * 0.85f, text)
        legend?.let { c.drawText(it, pad, bmp.height - pad, small) }
    }

    private fun ellipsize(s: String, p: Paint, max: Float): String {
        if (p.measureText(s) <= max) return s
        var t = s
        while (t.isNotEmpty() && p.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }
}
