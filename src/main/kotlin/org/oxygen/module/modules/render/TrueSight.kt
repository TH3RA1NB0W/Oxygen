package org.oxygen.module.modules.render

import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo

@ModuleInfo(name = "TrueSight", category = Category.Render)
object TrueSight : Module() {

	var entities by booleanSetting("Entities", false)
    var barriers by booleanSetting("Barriers", false)
}