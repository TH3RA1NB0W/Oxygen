package org.oxygen.module.modules.world

import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.UpdateEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.setting.settings.BooleanSetting

@ModuleInfo(name = "Check", category = Category.World)
class Check: Module() {

    companion object {
        @JvmStatic
        val serverLobby = BooleanSetting("ServerLobby", false)
    }

    init {
        addSetting(serverLobby)
    }

    @EventTarget
    fun onEvent(event: UpdateEvent) {

    }
}