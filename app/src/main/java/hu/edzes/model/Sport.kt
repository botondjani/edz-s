package hu.edzes.model

fun sportName(sport: String) = when (sport) {
    "run" -> "Futás"; "bike" -> "Kerékpár"; "swim" -> "Úszás"; "strength" -> "Súlyzós edzés"
    "hiit" -> "HIIT"; "walk" -> "Séta"; "football" -> "Foci"; else -> "Edzés"
}

fun sportEmoji(sport: String) = when (sport) {
    "run" -> "🏃"; "bike" -> "🚴"; "swim" -> "🏊"; "strength" -> "🏋️"; "hiit" -> "⏱️"; "walk" -> "🚶"; "football" -> "⚽"; else -> "💪"
}

/** A kardió sportokat az óra rögzíti; a többit (konditerem) az app. Tervpárosításnál a termi sportok felcserélhetők. */
fun isCardio(sport: String) = sport in setOf("run", "bike", "swim", "walk")
fun sportGroup(sport: String) = if (isCardio(sport) || sport == "football") sport else "gym"

fun stravaType(sport: String) = when (sport) {
    "run" -> "Run"; "bike" -> "Ride"; "swim" -> "Swim"; "strength" -> "WeightTraining"
    "hiit" -> "HighIntensityIntervalTraining"; "walk" -> "Walk"; "football" -> "Soccer"; else -> "Workout"
}

fun sportOfStrava(type: String) = when {
    type.endsWith("Run") -> "run"
    type.endsWith("Ride") -> "bike"
    type == "Swim" -> "swim"
    type == "WeightTraining" -> "strength"
    type == "HighIntensityIntervalTraining" || type == "HIIT" || type == "Crossfit" -> "hiit"
    type == "Walk" || type == "Hike" -> "walk"
    type == "Soccer" -> "football"
    else -> "other"
}
