package org.oxygen.module.modules.render

import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.Category
import org.oxygen.module.Module

@ModuleInfo(name = "BetterChat", category = Category.Render, toggle = true)
class BetterChat : Module() {

    val chatFont by booleanSetting("ChatFont", true)
    val chatCombine by booleanSetting("ChatCombine", true)
    val chatAnim by booleanSetting("ChatAnimation", true)
    val chatRect by booleanSetting("ChatRect", true)
}
