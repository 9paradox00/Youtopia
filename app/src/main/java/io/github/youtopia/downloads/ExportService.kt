package io.github.youtopia.downloads

import io.github.youtopia.LongWorkService
import io.github.youtopia.R
import io.github.youtopia.appContainer

/** For making ordinary files of downloads. That itself is up to [FileExports]. */
class ExportService : LongWorkService<Map<String, ExportState>>(id = 3003) {
    override val states get() = appContainer.exports.states

    override fun work(state: Map<String, ExportState>): Work? {
        val going = state.values.filterIsInstance<ExportState.Running>().ifEmpty { return null }
        return Work(getString(R.string.saving_file), going.map { it.progress }.average().toFloat())
    }
}
