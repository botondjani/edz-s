package hu.edzes.model

private fun sets(name: String, reps: String, restS: Int, weightKg: Double? = null, strava: String) =
    Block("sets", name, reps = reps, weightKg = weightKg, restS = restS, strava = strava)
private fun timed(name: String, durationS: Int, strava: String) = Block("timed", name, durationS = durationS, strava = strava)
private val WARM_UP = Block("segment", "Bemelegítés: karkörzés, guggolás", durationS = 180)

/** Otthoni erősítés, kb. 25 perc: két 7,5 kg-os súlyzó, pad, húzódzkodó. Köredzés, hogy a rövid időbe is beférjen az egész test. */
val HOME_STRENGTH = listOf(
    Workout(
        "Otthoni erő A", "strength", notes = "Hagyj minden sorozatban 1-2 ismétlést tartalékban.",
        blocks = listOf(WARM_UP, Block("repeat", sets = 3, restS = 90, blocks = listOf(
            sets("Húzódzkodás", "max", 45, strava = "PULL_UP_GENERIC"),
            sets("Fekvőtámasz", "10-15", 45, strava = "PUSH_UP_GENERIC"),
            sets("Bolgár guggolás, lábanként", "10", 45, 7.5, "DUMBBELL_BULGARIAN_SPLIT_SQUATS"),
            timed("Plank", 45, "PLANK_GENERIC"),
        ))),
    ),
    Workout(
        "Otthoni erő B", "strength", notes = "Hagyj minden sorozatban 1-2 ismétlést tartalékban.",
        blocks = listOf(WARM_UP, Block("repeat", sets = 3, restS = 90, blocks = listOf(
            sets("Fekvőtámasz, láb a padon", "8-12", 45, strava = "DECLINE_PUSH_UP"),
            sets("Egykezes evezés a padon, karonként", "15", 45, 7.5, "DUMBBELL_ROW"),
            sets("Egylábas román felhúzás, lábanként", "10", 45, 7.5, "SINGLE_LEG_ROMANIAN_DEADLIFTS"),
            sets("Vállnyomás kézisúlyzóval", "12", 45, 7.5, "OVERHEAD_DUMBBELL_PRESS"),
            timed("Oldalsó plank, bal", 30, "SIDE_PLANK"),
            timed("Oldalsó plank, jobb", 30, "SIDE_PLANK"),
        ))),
    ),
)
