package com.fityatra.app.data

import android.content.Context
import com.fityatra.app.domain.ExerciseLibrary
import com.fityatra.app.domain.LibraryExercise

/** Reads the bundled exercise library and remembers which version was already written to the database. */
interface ExerciseLibrarySource {
    fun seededVersion(): Int
    fun markSeeded(version: Int)
    fun load(): List<LibraryExercise>
}

class AssetExerciseLibrary(context: Context) : ExerciseLibrarySource {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("exercise_library", Context.MODE_PRIVATE)
    override fun seededVersion() = prefs.getInt("seeded_version", 0)
    override fun markSeeded(version: Int) { prefs.edit().putInt("seeded_version", version).apply() }
    override fun load(): List<LibraryExercise> =
        ExerciseLibrary.parse(app.assets.open(ExerciseLibrary.ASSET).bufferedReader().use { it.readText() })
}
