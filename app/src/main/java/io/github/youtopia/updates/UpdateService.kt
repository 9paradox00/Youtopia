package io.github.youtopia.updates

import io.github.youtopia.LongWorkService
import io.github.youtopia.R
import io.github.youtopia.appContainer

/** For an update. The update itself is [UpdateRepository]'s. */
class UpdateService : LongWorkService<UpdateState>(id = 3002) {
    override val states get() = appContainer.updates.state

    override fun work(state: UpdateState): Work? = when (state) {
        is UpdateState.Downloading, is UpdateState.Installing ->
            Work(getString(R.string.updating_to, state.update?.versionName.orEmpty()), (state as? UpdateState.Downloading)?.progress)
        else -> null
    }
}
