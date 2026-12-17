package com.fityatra.app.data.entities

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Date

/** One drink of water. Always stored in millilitres; shown in fl oz for lb users. */
@Entity(tableName = "water_entries", indices = [Index(value = ["epochDay"])])
data class WaterEntry(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** LocalDate.toEpochDay() of the day the water counts towards. */
    val epochDay: Long,
    val loggedAt: Date,
    val ml: Int
)
