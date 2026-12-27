package org.oxygen.module.modules.client

import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo

@ModuleInfo(name = "Rotations", category = Category.ClientSetting, noSetEnable = true)
object Rotations : Module() {
    val headValue by booleanSetting("Head", true)
    val bodyValue by booleanSetting("Body", true)

    val fullBodyValue by booleanSetting("FullBody", false)
    val fixedValue by modeSetting("SensitivityFixed", "New", arrayOf("None", "Old", "New"))
    val nanValue by booleanSetting("NaNCheck", true)

    val smoothSpeed by numberSetting("SmoothSpeed", 180.0, 0.0, 180.0, 10.0)
    val randomize by booleanSetting("Randomize", true)
    val modifyCrosshair by booleanSetting("ModifyCrosshair", true)
    val movementFix by booleanSetting("MovementFix", true)
}
