package com.storm3ds.emulator.ui.common.componentbuilders

import android.content.Context
import android.view.View
import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.ui.common.LayoutComponentViewBuilder
import com.storm3ds.emulator.ui.common.views.ModernDpadView

class RightDpadLayoutComponentViewBuilder : LayoutComponentViewBuilder() {
    override fun build(context: Context): View {
        return ModernDpadView(
            context = context,
            customInputs = listOf(Input.VB_R_UP, Input.VB_R_LEFT, Input.VB_R_DOWN, Input.VB_R_RIGHT),
            centerMark = "R",
        )
    }

    override fun getAspectRatio() = 1f
}
