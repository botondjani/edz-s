package hu.edzes.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hu.edzes.UiState
import hu.edzes.data.Activity
import hu.edzes.data.PLANNED
import hu.edzes.data.Planned
import hu.edzes.model.monday
import java.time.LocalDate

/** Egy hét napról napra: ami megvolt, és ami még hátravan. offset: 0 = ez a hét, −1 = múlt hét. */
@Composable
fun WeekDetail(planned: List<Planned>, activities: List<Activity>, today: LocalDate, offset: Int = 0, onClose: () -> Unit) {
    var week by rememberSaveable { mutableIntStateOf(offset) }
    var open by remember { mutableStateOf<Long?>(null) }
    val start = rememberStarter()
    val monday = today.plusWeeks(week.toLong()).monday()
    DetailPage("Heti edzések", rememberScrollState(), onClose) {
        WeekPanel(planned, activities, today, week, onOffset = { week = it })
        val plans = planned.filter { it.activityId == null && LocalDate.ofEpochDay(it.date).monday() == monday }
        if (week == 0 && plans.any { it.status == PLANNED })
            FilledTonalButton({ UiState.change = ChangeRequest(null) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Átrakom a hetet") }
        (0L..6L).map { monday.plusDays(it) }.forEach { day ->
            val done = activities.filter { dayOf(it.startMs) == day }.sortedBy { it.startMs }
            val left = plans.filter { it.date == day.toEpochDay() }
            if (done.isEmpty() && left.isEmpty()) return@forEach
            Section(fmtDay(day).replaceFirstChar { it.uppercase() })
            done.forEach { a -> ActivityCard(a) { open = a.id } }
            left.forEach { PlannedCard(it, start) }
        }
    }
    activities.firstOrNull { it.id == open }?.let { ActivityDialog(it) { open = null } }
}
