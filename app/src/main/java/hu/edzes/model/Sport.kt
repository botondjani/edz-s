package hu.edzes.model

fun sportName(sport: String) = when (sport) {
    "run" -> "Futás"; "bike" -> "Kerékpár"; "indoor" -> "Beltéri bicikli"; "swim" -> "Úszás"; "strength" -> "Súlyzós edzés"
    "hiit" -> "HIIT"; "walk" -> "Séta"; "football" -> "Foci"; else -> "Edzés"
}

fun sportEmoji(sport: String) = when (sport) {
    "run" -> "🏃"; "bike", "indoor" -> "🚴"; "swim" -> "🏊"; "strength" -> "🏋️"; "hiit" -> "⏱️"; "walk" -> "🚶"; "football" -> "⚽"; else -> "💪"
}

/** Folyamatos mozgás, sorozatok nélkül (szabadban GPS-szel); a többi konditermi. Tervpárosításnál a termi sportok felcserélhetők. */
fun isCardio(sport: String) = sport in setOf("run", "bike", "indoor", "swim", "walk", "football")

/** Focinál a kilométeridő semmit nem mond: tempó és részidők helyett hőtérkép van. */
fun hasPace(sport: String) = sport != "football"

/** Ezeknél nincs GPS: a telefon az időt (és a pulzust) méri, a távot a végén írjuk be. */
fun isIndoor(sport: String) = sport == "swim" || sport == "indoor"
fun isRide(sport: String) = sport == "bike" || sport == "indoor"
fun paceUnit(sport: String) = if (isRide(sport)) "km/h" else if (sport == "swim") "perc/100 m" else "perc/km"

fun sportGroup(sport: String) = if (isRide(sport)) "bike" else if (isCardio(sport)) sport else "gym"

/** virtual: görgős túra valódi útvonalon; a Strava ezt a kinti bringázástól külön kezeli. */
fun stravaType(sport: String, virtual: Boolean = false) = if (virtual) "VirtualRide" else when (sport) {
    "run" -> "Run"; "bike", "indoor" -> "Ride"; "swim" -> "Swim"; "strength" -> "WeightTraining"
    "hiit" -> "HighIntensityIntervalTraining"; "walk" -> "Walk"; "football" -> "Soccer"; else -> "Workout"
}

/** trainer: a Strava „beltéri görgő” jelölése. */
fun sportOfStrava(type: String, trainer: Boolean = false) = when {
    type.endsWith("Run") -> "run"
    type == "VirtualRide" || (trainer && type.endsWith("Ride")) -> "indoor"
    type.endsWith("Ride") -> "bike"
    type == "Swim" -> "swim"
    type == "WeightTraining" -> "strength"
    type == "HighIntensityIntervalTraining" || type == "HIIT" || type == "Crossfit" -> "hiit"
    type == "Walk" || type == "Hike" -> "walk"
    type == "Soccer" -> "football"
    else -> "other"
}
