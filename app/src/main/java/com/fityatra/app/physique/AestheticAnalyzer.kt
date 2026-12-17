package com.fityatra.app.physique

import com.fityatra.app.domain.Equipment
import kotlin.math.roundToInt

/** Which muscle areas an exercise trains: 1.0 for a direct set, 0.5 for a helper. */
object ExerciseZones {
    private fun m(vararg p: Pair<Zone, Double>) = p.toMap()

    private val byName: Map<String, Map<Zone, Double>> = mapOf(
        "bench press" to m(Zone.MID_CHEST to 1.0, Zone.LOWER_CHEST to 0.5, Zone.FRONT_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "incline bench press" to m(Zone.UPPER_CHEST to 1.0, Zone.FRONT_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "dumbbell press" to m(Zone.MID_CHEST to 1.0, Zone.LOWER_CHEST to 0.5, Zone.FRONT_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "incline dumbbell press" to m(Zone.UPPER_CHEST to 1.0, Zone.FRONT_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "push-ups" to m(Zone.MID_CHEST to 1.0, Zone.LOWER_CHEST to 0.5, Zone.FRONT_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "dips" to m(Zone.LOWER_CHEST to 1.0, Zone.TRICEPS to 1.0, Zone.FRONT_DELTS to 0.5),
        "chest fly" to m(Zone.MID_CHEST to 1.0, Zone.LOWER_CHEST to 0.5),
        "low-to-high cable fly" to m(Zone.UPPER_CHEST to 1.0),
        "high-to-low cable fly" to m(Zone.LOWER_CHEST to 1.0),
        "decline bench press" to m(Zone.LOWER_CHEST to 1.0, Zone.TRICEPS to 0.5),
        "decline push-ups" to m(Zone.UPPER_CHEST to 1.0, Zone.FRONT_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "incline push-ups" to m(Zone.LOWER_CHEST to 1.0, Zone.TRICEPS to 0.5),
        "pull-ups" to m(Zone.LATS to 1.0, Zone.BICEPS to 0.5, Zone.UPPER_BACK to 0.5),
        "chin-ups" to m(Zone.LATS to 1.0, Zone.BICEPS to 1.0),
        "lat pulldown" to m(Zone.LATS to 1.0, Zone.BICEPS to 0.5),
        "straight-arm pulldown" to m(Zone.LATS to 1.0),
        "barbell row" to m(Zone.UPPER_BACK to 1.0, Zone.LATS to 0.5, Zone.REAR_DELTS to 0.5, Zone.BICEPS to 0.5),
        "dumbbell row" to m(Zone.LATS to 1.0, Zone.UPPER_BACK to 0.5, Zone.BICEPS to 0.5),
        "t-bar row" to m(Zone.UPPER_BACK to 1.0, Zone.LATS to 0.5, Zone.REAR_DELTS to 0.5),
        "inverted row" to m(Zone.UPPER_BACK to 1.0, Zone.LATS to 0.5, Zone.BICEPS to 0.5),
        "deadlift" to m(Zone.GLUTES to 1.0, Zone.HAMSTRINGS to 0.5, Zone.UPPER_BACK to 0.5),
        "romanian deadlift" to m(Zone.HAMSTRINGS to 1.0, Zone.GLUTES to 0.5),
        "overhead press" to m(Zone.FRONT_DELTS to 1.0, Zone.SIDE_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "dumbbell shoulder press" to m(Zone.FRONT_DELTS to 1.0, Zone.SIDE_DELTS to 0.5, Zone.TRICEPS to 0.5),
        "arnold press" to m(Zone.FRONT_DELTS to 1.0, Zone.SIDE_DELTS to 0.5),
        "pike push-up" to m(Zone.FRONT_DELTS to 1.0, Zone.TRICEPS to 0.5),
        "lateral raises" to m(Zone.SIDE_DELTS to 1.0),
        "cable lateral raise" to m(Zone.SIDE_DELTS to 1.0),
        "upright row" to m(Zone.SIDE_DELTS to 1.0, Zone.UPPER_BACK to 0.5),
        "front raises" to m(Zone.FRONT_DELTS to 1.0),
        "rear delt fly" to m(Zone.REAR_DELTS to 1.0),
        "reverse pec deck" to m(Zone.REAR_DELTS to 1.0),
        "face pull" to m(Zone.REAR_DELTS to 1.0, Zone.UPPER_BACK to 0.5),
        "band pull-apart" to m(Zone.REAR_DELTS to 1.0, Zone.UPPER_BACK to 0.5),
        "close-grip bench press" to m(Zone.TRICEPS to 1.0, Zone.MID_CHEST to 0.5),
        "tricep dips" to m(Zone.TRICEPS to 1.0, Zone.LOWER_CHEST to 0.5),
        "diamond push-ups" to m(Zone.TRICEPS to 1.0, Zone.MID_CHEST to 0.5),
        "squat" to m(Zone.QUADS to 1.0, Zone.GLUTES to 0.5),
        "front squat" to m(Zone.QUADS to 1.0, Zone.GLUTES to 0.5),
        "leg press" to m(Zone.QUADS to 1.0, Zone.GLUTES to 0.5),
        "goblet squat" to m(Zone.QUADS to 1.0, Zone.GLUTES to 0.5),
        "jump squats" to m(Zone.QUADS to 0.5),
        "lunges" to m(Zone.QUADS to 1.0, Zone.GLUTES to 1.0),
        "bulgarian split squat" to m(Zone.QUADS to 1.0, Zone.GLUTES to 1.0),
        "step-ups" to m(Zone.QUADS to 1.0, Zone.GLUTES to 0.5),
        "leg extension" to m(Zone.QUADS to 1.0),
        "leg curl" to m(Zone.HAMSTRINGS to 1.0),
        "hip thrust" to m(Zone.GLUTES to 1.0, Zone.HAMSTRINGS to 0.5),
        "glute bridge" to m(Zone.GLUTES to 1.0, Zone.HAMSTRINGS to 0.5),
        "calf raises" to m(Zone.CALVES to 1.0),
        "seated calf raise" to m(Zone.CALVES to 1.0),
        "plank" to m(Zone.ABS to 0.5),
        "crunches" to m(Zone.ABS to 1.0),
        "cable crunch" to m(Zone.ABS to 1.0),
        "leg raises" to m(Zone.ABS to 1.0),
        "hanging leg raise" to m(Zone.ABS to 1.0),
        "reverse crunch" to m(Zone.ABS to 1.0),
        "mountain climbers" to m(Zone.ABS to 0.5),
        "dead bug" to m(Zone.ABS to 0.5),
        "bicycle crunches" to m(Zone.ABS to 0.5, Zone.OBLIQUES to 0.5),
        "russian twists" to m(Zone.OBLIQUES to 1.0),
        "side plank" to m(Zone.OBLIQUES to 1.0)
    )

    /** Keyword fallback for custom exercises. Order matters: the first match wins. */
    private val keywords: List<Pair<Regex, Map<Zone, Double>>> = listOf(
        Regex("incline.*(press|fly|flye)|low.to.high|decline push") to m(Zone.UPPER_CHEST to 1.0, Zone.FRONT_DELTS to 0.5),
        Regex("decline.*(press|fly)|high.to.low|\\bdip") to m(Zone.LOWER_CHEST to 1.0, Zone.TRICEPS to 0.5),
        Regex("bench|chest|pec|push.?up|fly|flye") to m(Zone.MID_CHEST to 1.0),
        Regex("lateral|side raise|y.raise") to m(Zone.SIDE_DELTS to 1.0),
        Regex("rear delt|reverse fly|face pull|pull.apart") to m(Zone.REAR_DELTS to 1.0),
        Regex("overhead press|shoulder press|military") to m(Zone.FRONT_DELTS to 1.0, Zone.SIDE_DELTS to 0.5),
        Regex("pulldown|pull.?up|chin.?up|pullover") to m(Zone.LATS to 1.0),
        Regex("row|shrug") to m(Zone.UPPER_BACK to 1.0, Zone.LATS to 0.5),
        Regex("curl") to m(Zone.BICEPS to 1.0),
        Regex("tricep|pushdown|skull|kickback") to m(Zone.TRICEPS to 1.0),
        Regex("calf") to m(Zone.CALVES to 1.0),
        Regex("hip thrust|glute|kickback|abduct") to m(Zone.GLUTES to 1.0),
        Regex("hamstring|nordic|good morning|rdl") to m(Zone.HAMSTRINGS to 1.0),
        Regex("squat|lunge|leg press|extension|step") to m(Zone.QUADS to 1.0),
        Regex("oblique|twist|woodchop|side plank") to m(Zone.OBLIQUES to 1.0),
        Regex("crunch|ab |abs|sit.?up|leg raise|hollow") to m(Zone.ABS to 1.0)
    )

    fun of(exerciseName: String): Map<Zone, Double> {
        val n = exerciseName.trim().lowercase()
        byName[n]?.let { return it }
        return keywords.firstOrNull { it.first.containsMatchIn(n) }?.second ?: emptyMap()
    }
}

/** A suggested add-on exercise. [name] matches a built-in library exercise. */
data class AddOn(val name: String, val sets: Int, val reps: Int, val repText: String, val cue: String)

enum class Source(val label: String) { PHOTO("Photo"), TRAINING("Training log"), SELF("You") }

data class Reason(val source: Source, val text: String)

data class FocusArea(val zone: Zone, val score: Int, val reasons: List<Reason>, val addOns: List<AddOn>)

/** One logged set, reduced to what the training-balance check needs. */
data class LoggedSet(val exerciseName: String, val epochDay: Long)

data class TrainingBalance(
    val weeks: Double,
    val workouts: Int,
    /** Weighted sets per week by zone. */
    val weekly: Map<Zone, Double>
) {
    val enoughData get() = workouts >= AestheticAnalyzer.MIN_WORKOUTS
}

data class AestheticReport(
    val focus: List<FocusArea>,
    val balance: TrainingBalance,
    /** Plain-language notes on the photo measurements (what was and wasn't measurable). */
    val photoNotes: List<String>
)

object AestheticAnalyzer {
    const val MIN_WORKOUTS = 3
    const val WINDOW_DAYS = 42

    /** Weekly direct-set floor per zone, below which the zone counts as under-trained. */
    val weeklyFloor: Map<Zone, Double> = mapOf(
        Zone.UPPER_CHEST to 3.0, Zone.MID_CHEST to 3.0, Zone.LOWER_CHEST to 2.0,
        Zone.FRONT_DELTS to 2.0, Zone.SIDE_DELTS to 6.0, Zone.REAR_DELTS to 4.0,
        Zone.LATS to 6.0, Zone.UPPER_BACK to 5.0,
        Zone.BICEPS to 4.0, Zone.TRICEPS to 4.0,
        Zone.ABS to 4.0, Zone.OBLIQUES to 2.0,
        Zone.QUADS to 6.0, Zone.HAMSTRINGS to 4.0, Zone.GLUTES to 4.0, Zone.CALVES to 3.0
    )

    // Photo thresholds (estimates from a single silhouette; kept deliberately loose).
    const val V_TAPER_LOW = 1.3
    const val LAT_FLARE_LOW = 1.2
    const val UPPER_CHEST_FILL_LOW = 0.72
    const val BELLY_HIGH = 1.0
    const val GLUTE_SHELF_LOW = 0.05

    fun balance(sets: List<LoggedSet>, today: Long): TrainingBalance {
        val recent = sets.filter { it.epochDay > today - WINDOW_DAYS && it.epochDay <= today }
        if (recent.isEmpty()) return TrainingBalance(0.0, 0, emptyMap())
        val first = recent.minOf { it.epochDay }
        val weeks = ((today - first + 1) / 7.0).coerceIn(1.0, WINDOW_DAYS / 7.0)
        val totals = mutableMapOf<Zone, Double>()
        recent.forEach { s -> ExerciseZones.of(s.exerciseName).forEach { (z, w) -> totals[z] = (totals[z] ?: 0.0) + w } }
        return TrainingBalance(weeks, recent.map { it.epochDay }.distinct().size, totals.mapValues { it.value / weeks })
    }

    fun analyze(
        measures: Map<PhysiqueView, Map<String, Double>>,
        balance: TrainingBalance,
        selfFlags: Set<Zone>,
        equipment: Equipment
    ): AestheticReport {
        val reasons = mutableMapOf<Zone, MutableList<Reason>>()
        val score = mutableMapOf<Zone, Int>()
        fun add(z: Zone, src: Source, text: String, pts: Int) {
            reasons.getOrPut(z) { mutableListOf() } += Reason(src, text)
            score[z] = (score[z] ?: 0) + pts
        }
        val notes = mutableListOf<String>()

        // --- Photos ---
        val front = measures[PhysiqueView.FRONT].orEmpty()
        val back = measures[PhysiqueView.BACK].orEmpty()
        val side = measures[PhysiqueView.SIDE].orEmpty()
        if (front["armsTouching"] == 1.0 || back["armsTouching"] == 1.0)
            notes += "Your arms touched your sides in a front or back photo, so waist-based ratios were skipped. Hold your arms a little out next time."
        front["shoulderToWaist"]?.let { r ->
            notes += "Shoulder-to-waist ratio ${fmt(r)} (front)."
            if (r < V_TAPER_LOW) add(Zone.SIDE_DELTS, Source.PHOTO, "Shoulders look narrow next to your waist (ratio ${fmt(r)}). Wider side delts build the V-shape.", 2)
        }
        back["upperToWaist"]?.let { r ->
            notes += "Back width-to-waist ratio ${fmt(r)}."
            if (r < LAT_FLARE_LOW) add(Zone.LATS, Source.PHOTO, "Your back doesn't flare much wider than your waist (ratio ${fmt(r)}).", 2)
        }
        side["upperChestFill"]?.let { r ->
            notes += "Upper chest fill ${(r * 100).roundToInt()}% of mid-chest (side)."
            if (r < UPPER_CHEST_FILL_LOW) add(Zone.UPPER_CHEST, Source.PHOTO, "From the side, your chest slopes away below the collarbone; the upper chest looks flatter than the middle.", 2)
        }
        side["bellyToChest"]?.let { r ->
            if (r > BELLY_HIGH) add(Zone.ABS, Source.PHOTO, "Your midsection sticks out about as far as your chest. Core work helps, and body-fat changes come mostly from diet.", 1)
        }
        side["gluteShelf"]?.let { r ->
            if (r < GLUTE_SHELF_LOW) add(Zone.GLUTES, Source.PHOTO, "From the side, your glutes don't project much past your lower back.", 2)
        }
        if (measures.isEmpty()) notes += "No photo measurements: the photos couldn't be measured."
        if (PhysiqueView.SIDE in measures && side.isEmpty()) notes += "The side photo couldn't tell which way you were facing, so chest and glute profile were skipped."

        // --- Training log ---
        if (balance.enoughData) {
            Zone.entries.forEach { z ->
                val perWeek = balance.weekly[z] ?: 0.0
                val floor = weeklyFloor[z] ?: return@forEach
                if (perWeek < floor) {
                    val text = if (perWeek < 0.5) "Almost no direct sets in your last ${balance.weeks.roundToInt()} weeks."
                    else "About ${fmt(perWeek)} sets a week; aim for at least ${floor.roundToInt()}."
                    add(z, Source.TRAINING, text, if (perWeek < 0.5) 2 else 1)
                }
            }
            val chest = listOf(Zone.UPPER_CHEST, Zone.MID_CHEST, Zone.LOWER_CHEST).sumOf { balance.weekly[it] ?: 0.0 }
            val upper = balance.weekly[Zone.UPPER_CHEST] ?: 0.0
            if (chest >= 4 && upper / chest < 0.25) {
                add(Zone.UPPER_CHEST, Source.TRAINING, "Only ${(upper / chest * 100).roundToInt()}% of your chest work is incline; flat pressing builds the middle and lower chest most.", 1)
            }
        } else {
            notes += "Log at least $MIN_WORKOUTS workouts to compare what you train against what shows."
        }

        // --- Self check ---
        selfFlags.forEach { add(it, Source.SELF, "You marked this as an area you want to bring up.", 3) }

        val focus = score.entries
            .filter { (z, s) -> s >= 2 || reasons[z]!!.any { it.source != Source.TRAINING } }
            .sortedWith(compareByDescending<Map.Entry<Zone, Int>> { it.value }.thenBy { it.key.ordinal })
            .take(5)
            .map { (z, s) -> FocusArea(z, s, reasons[z]!!, addOns(z, equipment)) }
        return AestheticReport(focus, balance, notes)
    }

    private fun iso(name: String, cue: String) = AddOn(name, 3, 12, "12–15", cue)
    private fun comp(name: String, cue: String) = AddOn(name, 3, 10, "8–12", cue)

    /** Two add-on exercises per zone that fit the trainee's equipment. All are in the built-in library. */
    fun addOns(z: Zone, eq: Equipment): List<AddOn> {
        val gym = eq == Equipment.FULL_GYM
        val db = eq == Equipment.DUMBBELLS
        return when (z) {
            Zone.UPPER_CHEST -> when {
                gym -> listOf(comp("Incline Dumbbell Press", "Bench at 30°; lower to the upper chest."), iso("Low-to-High Cable Fly", "Sweep up to chin height, squeeze at the top."))
                db -> listOf(comp("Incline Dumbbell Press", "Bench at 30°; lower to the upper chest."), comp("Decline Push-ups", "Feet on a bench, hands under the shoulders."))
                else -> listOf(comp("Decline Push-ups", "Feet on a chair or step, body in a straight line."), comp("Pike Push-up", "Hips high; works the upper chest and shoulders."))
            }
            Zone.LOWER_CHEST -> when {
                gym -> listOf(comp("Dips", "Lean forward slightly to shift work to the chest."), iso("High-to-Low Cable Fly", "Bring hands down and together in front of the hips."))
                db -> listOf(comp("Dips", "Between two sturdy chairs; lean forward."), comp("Incline Push-ups", "Hands on a bench, push down and in."))
                else -> listOf(comp("Dips", "Between two sturdy chairs; lean forward."), comp("Incline Push-ups", "Hands on a bench or counter."))
            }
            Zone.MID_CHEST -> when {
                gym -> listOf(comp("Bench Press", "Shoulder blades pinned, full range."), iso("Chest Fly", "Slight bend in the elbows, deep stretch."))
                db -> listOf(comp("Dumbbell Press", "Full range; touch the chest."), iso("Chest Fly", "Slight bend in the elbows, deep stretch."))
                else -> listOf(comp("Push-ups", "Slow lowering, chest to the floor."), comp("Diamond Push-ups", "Hands close; squeezes the inner chest."))
            }
            Zone.SIDE_DELTS -> when {
                gym -> listOf(iso("Lateral Raises", "Lead with the elbows, stop at shoulder height."), iso("Cable Lateral Raise", "Cable at hip height, constant tension."))
                db -> listOf(iso("Lateral Raises", "Lead with the elbows, stop at shoulder height."), comp("Arnold Press", "Rotate palms out as you press."))
                else -> listOf(comp("Pike Push-up", "Hips high, head between the hands."), iso("Lateral Raises", "Use water bottles or a backpack if you have no weights."))
            }
            Zone.FRONT_DELTS -> when {
                gym -> listOf(comp("Overhead Press", "Glutes tight, bar over mid-foot."), iso("Front Raises", "Raise to eye level, no swinging."))
                db -> listOf(comp("Dumbbell Shoulder Press", "Press up and slightly in."), iso("Front Raises", "Raise to eye level, no swinging."))
                else -> listOf(comp("Pike Push-up", "Hips high, head between the hands."), comp("Decline Push-ups", "Feet raised shifts work to the shoulders."))
            }
            Zone.REAR_DELTS -> when {
                gym -> listOf(iso("Reverse Pec Deck", "Arms wide, squeeze the back of the shoulders."), iso("Face Pull", "Pull to the forehead, elbows high."))
                db -> listOf(iso("Rear Delt Fly", "Hinge forward, lead with the elbows."), iso("Band Pull-Apart", "Arms straight, pull the band to the chest."))
                else -> listOf(iso("Band Pull-Apart", "Arms straight, pull the band to the chest."), comp("Inverted Row", "Pull to the upper chest, elbows flared."))
            }
            Zone.LATS -> when {
                gym -> listOf(comp("Lat Pulldown", "Pull elbows down to the ribs, chest up."), iso("Straight-Arm Pulldown", "Arms straight, sweep the bar to the thighs."))
                db -> listOf(comp("Dumbbell Row", "Pull to the hip, not the chest."), comp("Pull-ups", "A doorway bar works; use a band if needed."))
                else -> listOf(comp("Pull-ups", "Full hang to chin over the bar."), comp("Inverted Row", "Under a sturdy table or bar."))
            }
            Zone.UPPER_BACK -> when {
                gym -> listOf(comp("T-Bar Row", "Chest supported if you can; squeeze the shoulder blades."), iso("Face Pull", "Pull to the forehead, elbows high."))
                db -> listOf(comp("Dumbbell Row", "Squeeze the shoulder blade at the top."), iso("Rear Delt Fly", "Hinge forward, lead with the elbows."))
                else -> listOf(comp("Inverted Row", "Squeeze the shoulder blades together."), iso("Band Pull-Apart", "Arms straight, slow return."))
            }
            Zone.BICEPS -> when {
                gym -> listOf(comp("Barbell Curl", "Elbows still, no swinging."), iso("Hammer Curl", "Neutral grip; builds arm thickness."))
                db -> listOf(comp("Dumbbell Curl", "Turn the palm up as you lift."), iso("Hammer Curl", "Neutral grip; builds arm thickness."))
                else -> listOf(comp("Chin-ups", "Palms facing you, full range."), comp("Inverted Row", "Underhand grip to bias the biceps."))
            }
            Zone.TRICEPS -> when {
                gym -> listOf(iso("Tricep Pushdown", "Elbows pinned to your sides."), iso("Overhead Tricep Extension", "Deep stretch behind the head."))
                db -> listOf(iso("Overhead Tricep Extension", "Deep stretch behind the head."), comp("Skull Crushers", "Lower to the forehead, elbows in."))
                else -> listOf(comp("Diamond Push-ups", "Hands together under the chest."), comp("Tricep Dips", "Upright torso, between chairs or on a bench."))
            }
            Zone.ABS -> when {
                gym -> listOf(iso("Hanging Leg Raise", "Curl the pelvis up, no swinging."), iso("Cable Crunch", "Round the spine, ribs to hips."))
                db -> listOf(iso("Leg Raises", "Lower back pressed to the floor."), iso("Reverse Crunch", "Roll the hips off the floor."))
                else -> listOf(iso("Reverse Crunch", "Roll the hips off the floor."), iso("Leg Raises", "Lower back pressed to the floor."))
            }
            Zone.OBLIQUES -> listOf(AddOn("Side Plank", 3, 30, "30–45 s", "Hips high, body in a straight line."), iso("Russian Twists", "Rotate from the ribs, not the arms."))
            Zone.QUADS -> when {
                gym -> listOf(comp("Front Squat", "Upright torso, knees forward."), iso("Leg Extension", "Pause at the top."))
                db -> listOf(comp("Goblet Squat", "Elbows inside the knees at the bottom."), comp("Bulgarian Split Squat", "Front knee travels forward."))
                else -> listOf(comp("Bulgarian Split Squat", "Rear foot on a chair."), comp("Step-ups", "Drive through the front heel."))
            }
            Zone.HAMSTRINGS -> when {
                gym -> listOf(iso("Leg Curl", "Slow on the way down."), comp("Romanian Deadlift", "Hips back, slight knee bend, flat back."))
                db -> listOf(comp("Romanian Deadlift", "Hips back, slight knee bend, flat back."), iso("Glute Bridge", "Feet further out to bias the hamstrings."))
                else -> listOf(iso("Glute Bridge", "Feet further out, single leg when easy."), comp("Bulgarian Split Squat", "Lean forward a little."))
            }
            Zone.GLUTES -> when {
                gym || db -> listOf(comp("Hip Thrust", "Chin tucked, pause at the top."), comp("Bulgarian Split Squat", "Lean forward slightly to load the glute."))
                else -> listOf(iso("Glute Bridge", "Squeeze hard at the top; go single-leg when easy."), comp("Bulgarian Split Squat", "Lean forward slightly to load the glute."))
            }
            Zone.CALVES -> when {
                gym -> listOf(iso("Calf Raises", "Full stretch at the bottom, pause at the top."), iso("Seated Calf Raise", "Knees bent targets the lower calf."))
                else -> listOf(iso("Calf Raises", "On a step for full range; single leg when easy."), iso("Jump Rope", "Stay on the balls of your feet."))
            }
        }
    }

    private fun fmt(d: Double) = String.format(java.util.Locale.US, "%.2f", d).trimEnd('0').trimEnd('.')
}
