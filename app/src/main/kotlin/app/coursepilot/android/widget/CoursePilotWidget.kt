package app.coursepilot.android.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.coursepilot.android.MainActivity
import app.coursepilot.android.R
import app.coursepilot.android.data.AppGraph
import app.coursepilot.model.AcademicItemType
import app.coursepilot.model.AttendanceState
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CoursePilotWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = load(context)
        provideContent { WidgetBody(snapshot, context) }
    }

    private suspend fun load(context: Context): WidgetSnapshot {
        val graph = AppGraph.get(context)
        val pending = graph.database.attendanceDao().observeAll().first()
            .count {
                it.state in setOf(
                    AttendanceState.Discovered.name,
                    AttendanceState.AwaitingConfirmation.name,
                    AttendanceState.Unknown.name,
                )
            }
        val nextDue = graph.database.academicDao().allWithDueDate()
            .filter {
                it.type == AcademicItemType.Assignment.name || it.type == AcademicItemType.Exam.name
            }
            .mapNotNull { it.dueAt }
            .filter { it > System.currentTimeMillis() }
            .minOrNull()
        return WidgetSnapshot(pending, nextDue)
    }
}

private data class WidgetSnapshot(val pendingAttendance: Int, val nextDueAt: Long?)

@Composable
private fun WidgetBody(snapshot: WidgetSnapshot, context: Context) {
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(ColorProvider(Color(0xFFF7F7FA)))
            .padding(14.dp)
            .clickable(actionStartActivity(android.content.Intent(context, MainActivity::class.java))),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Text(
            text = context.getString(R.string.app_name),
            style = TextStyle(
                color = ColorProvider(Color(0xFF1A1A1A)),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            ),
        )
        Text(
            text = if (snapshot.pendingAttendance == 0) {
                "暂无待处理签到"
            } else {
                "待处理签到 ${snapshot.pendingAttendance} 个"
            },
            style = TextStyle(
                color = if (snapshot.pendingAttendance > 0) {
                    ColorProvider(Color(0xFFB3261E))
                } else {
                    ColorProvider(Color(0xFF5F6368))
                },
                fontSize = 14.sp,
            ),
        )
        Text(
            text = snapshot.nextDueAt?.let {
                "最近截止 " + SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(it))
            } ?: "暂无近期截止",
            style = TextStyle(color = ColorProvider(Color(0xFF5F6368)), fontSize = 12.sp),
        )
    }
}

class CoursePilotWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CoursePilotWidget()
}
