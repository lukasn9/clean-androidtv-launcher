package com.cleanlauncher.tv.system

import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager

/** One source to switch to: an HDMI (or other physical) port, or the TV tuner. */
class TvSource(
    val id: String,
    /** The user's name for it (renamed in Android's input settings), else the connected device's, else the port's. */
    val name: String,
    /** The port name, when [name] is something else ("HDMI 2" under "Soundbar"). */
    val port: String?,
    val kind: Kind,
    val state: State,
    val intent: Intent,
) {
    enum class Kind { Hdmi, Tuner, Other }
    enum class State { Connected, Standby, Disconnected }
}

/**
 * The TV's physical inputs, read from the TV input framework. Switching hands the input to the TV's own player
 * (Live TV), the same way the system's input menu does.
 */
object TvInputs {
    /** AOSP names hardware inputs "<service>/HW<n>" and HDMI-CEC devices "<service>/HDMI<addr>". */
    private val HardwareId = Regex("""/(HW|HDMI)[0-9A-Fa-f]+$""")

    fun list(context: Context): List<TvSource> {
        val manager = context.getSystemService(TvInputManager::class.java) ?: return emptyList()
        val infos = runCatching { manager.tvInputList }.getOrNull().orEmpty()
        val hardware = infos.filter { HardwareId.containsMatchIn(it.id) }
        val pm = context.packageManager

        // HDMI-CEC devices show up as children of their port, named after the device ("PlayStation 5").
        val children = hardware.filter { it.parentId != null }.groupBy { it.parentId }

        val ports = hardware
            .filter { it.parentId == null && it.isPassthroughInput }
            .map { info ->
                val port = info.loadLabel(context).toString()
                val custom = info.loadCustomLabel(context)?.toString()?.takeIf { it.isNotBlank() }
                val device = children[info.id]?.firstOrNull()?.loadLabel(context)?.toString()?.takeIf { it.isNotBlank() }
                val name = custom ?: device ?: port
                TvSource(
                    id = info.id,
                    name = name,
                    port = port.takeIf { it != name },
                    kind = if (info.type == TvInputInfo.TYPE_HDMI) TvSource.Kind.Hdmi else TvSource.Kind.Other,
                    state = state(manager, info.id),
                    intent = Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.id)),
                )
            }
            .sortedWith(compareBy({ it.kind != TvSource.Kind.Hdmi }, { it.port ?: it.name }))

        // One "TV" entry for the antenna/cable tuners: Live TV picks up the last channel.
        val tuner = hardware.firstOrNull { it.type == TvInputInfo.TYPE_TUNER && it.parentId == null }
        val live = tuner?.let {
            val intent = Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)
            if (intent.resolveActivity(pm) == null) null
            else TvSource(it.id, "TV", null, TvSource.Kind.Tuner, TvSource.State.Connected, intent)
        }
        return listOfNotNull(live) + ports
    }

    private fun state(manager: TvInputManager, id: String) = when (runCatching { manager.getInputState(id) }.getOrDefault(0)) {
        TvInputManager.INPUT_STATE_CONNECTED -> TvSource.State.Connected
        TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> TvSource.State.Standby
        else -> TvSource.State.Disconnected
    }

    fun stateLabel(state: TvSource.State) = when (state) {
        TvSource.State.Connected -> "Connected"
        TvSource.State.Standby -> "Standby"
        TvSource.State.Disconnected -> "Not connected"
    }
}
