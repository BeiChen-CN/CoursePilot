package app.coursepilot.android.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.coursepilot.android.data.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Quick Settings tile: one-shot attendance check; never starts a poller. */
class AttendanceTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val graph = AppGraph.get(applicationContext)
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            label = "检查中…"
            updateTile()
        }
        job?.cancel()
        job = scope.launch {
            val result = runCatching { graph.attendance.checkAll() }.getOrNull()
            val pending = graph.attendanceRepository.observeAll().first()
                .count { it.isPending }
            qsTile?.apply {
                state = if (result?.error == null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                label = if (result?.error != null) "签到检查失败" else "签到 · $pending"
                subtitle = result?.error ?: if (pending == 0) "暂无待处理" else "$pending 个待处理"
                updateTile()
            }
        }
    }

    private fun refreshTile() {
        val graph = AppGraph.get(applicationContext)
        job?.cancel()
        job = scope.launch {
            val pending = graph.attendanceRepository.observeAll().first()
                .count { it.isPending }
            qsTile?.apply {
                state = Tile.STATE_ACTIVE
                label = "签到 · $pending"
                subtitle = if (pending == 0) "立即检查" else "$pending 个待处理"
                updateTile()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
