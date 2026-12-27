package org.oxygen.file.files

import org.oxygen.module.Category
import java.io.File

class ClientConfig : ModuleConfig("clientsetting", { it.category == Category.ClientSetting }) {

    /**
     * Legacy profile directories saved before `clientsetting.json` existed keep ClientSetting modules
     * inside `Module.json`; read them from there when this file is absent (never writes on load).
     */
    override fun applyFromDir(dir: File): Boolean {
        val own = File(dir, fileName)
        if (own.isFile) return applyFromFile(own)
        val legacyInProfile = File(dir, "Module.json")
        if (legacyInProfile.isFile) return applyFromFile(legacyInProfile)
        return super.applyFromDir(dir)
    }
}
