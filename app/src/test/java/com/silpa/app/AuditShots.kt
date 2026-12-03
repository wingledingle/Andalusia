package com.silpa.app

import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.silpa.core.design.SilpaTheme
import com.silpa.feature.bank.BankScreen
import com.silpa.feature.studio.DrawMode
import com.silpa.feature.studio.FillMode
import com.silpa.feature.studio.Panel
import com.silpa.feature.studio.StudioScreen
import com.silpa.feature.studio.StudioViewModel
import com.silpa.feature.studio.Tool
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/** Renders every studio state for the UI audit (phone 360×640dp unless noted). */
@Config(qualifiers = "w360dp-h640dp-xxhdpi")
abstract class Audit(private val name: String, private val setup: StudioViewModel.() -> Unit) : ShotBase() {
    @Test fun shot() {
        val id = sampleProject()
        lateinit var vm: StudioViewModel
        compose.setContent { SilpaTheme { vm = androidx.lifecycle.viewmodel.compose.viewModel(); StudioScreen(id, onBack = {}, vm = vm) } }
        compose.waitUntil(20_000) { vm.doc != null }
        compose.runOnIdle { vm.setup() }
        compose.waitForIdle(); Thread.sleep(1200); compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/audit/$name.png")
    }
}

class A01Brush : Audit("01_brush", {})
class A02Shapes : Audit("02_shapes", { shapesOpen = true; selectDrawMode(DrawMode.Polygon) })
class A03Select : Audit("03_select", { tool = Tool.Select })
class A04Move : Audit("04_move", { tool = Tool.Transform; beginTransform() })
class A05Gradient : Audit("05_gradient", { tool = Tool.Fill; fillMode = FillMode.Linear })
class A06BrushStudio : Audit("06_brush_studio", { panel = Panel.BrushStudio })
class A07Color : Audit("07_color", { panel = Panel.Color })
class A08Layers : Audit("08_layers", { panel = Panel.Layers })
class A09Adjust : Audit("09_adjust", { actionsTab = 1; panel = Panel.Actions })
class A10Comic : Audit("10_comic", { actionsTab = 2; panel = Panel.Actions })
class A11Guides : Audit("11_guides", { actionsTab = 3; panel = Panel.Actions })
class A12Animate : Audit("12_animate", { actionsTab = 4; panel = Panel.Actions; setAnimation(doc!!.animation.copy(enabled = true)) })
class A13Canvas : Audit("13_canvas", { actionsTab = 5; panel = Panel.Actions })
class A14Share : Audit("14_share", { actionsTab = 6; panel = Panel.Actions })
class A15Prefs : Audit("15_prefs", { actionsTab = 7; panel = Panel.Actions })
class A16Timeline : Audit("16_timeline", { setAnimation(doc!!.animation.copy(enabled = true)) })
class A17Eraser : Audit("17_eraser", { tool = Tool.Eraser })
@Config(qualifiers = "w1280dp-h800dp-hdpi") class A18TabletColor : Audit("18_tablet_color", { panel = Panel.Color })

@Config(qualifiers = "w360dp-h640dp-xxhdpi")
class A19Bank : ShotBase() {
    @Test fun shot() {
        // Skip the starter-pack import (it crashes this host JVM's graphics stack) to render the screen itself.
        File(compose.activity.filesDir, "bank").apply { mkdirs(); File(this, ".starter").writeText("1") }
        compose.setContent { SilpaTheme { BankScreen() } }
        compose.waitForIdle(); Thread.sleep(800); compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/audit/19_bank.png")
    }
}

class A20LayersRich : Audit("20_layers_rich", {
    addFolder()
    addAdjustmentLayer(com.silpa.engine.FilterKind.Curves)
    addMask(doc!!.layers.indexOfFirst { it.name == "Ink" })
    panel = Panel.Layers
})
class A21MaskEditing : Audit("21_mask_editing", { addMask(doc!!.activeIndex) })
class A22Clone : Audit("22_clone", { selectTool(Tool.Clone); setCloneSource(500f, 800f) })
@Config(qualifiers = "w1280dp-h800dp-hdpi") class A23TabletDocked : Audit("23_tablet_docked", { applyWorkspace(com.silpa.feature.studio.Workspace.builtIns[0]); panel = Panel.Brushes })
class A24Warp : Audit("24_warp", { tool = Tool.Transform; beginTransform(); chooseTransformMode(com.silpa.feature.studio.TransformMode.Warp); moveWarpHandle(5, warpHandles[10] + 120f, warpHandles[11] + 80f) })
class A25Liquify : Audit("25_liquify", { tool = Tool.Transform; beginTransform(); chooseTransformMode(com.silpa.feature.studio.TransformMode.Liquify); repeat(12) { liquifyAt(540f, 900f, 14f, 0f) } })
class A26Vector : Audit("26_vector", {
    addVectorLayer()
    strokeBegin(com.silpa.engine.StrokePoint(200f, 300f, 0.6f, 0f, 0), false)
    for (i in 1..30) strokeMove(com.silpa.engine.StrokePoint(200f + i * 20f, 300f + kotlin.math.sin(i / 4.0).toFloat() * 120f, 0.6f, 0f, i * 16L))
    strokeEnd()
    tool = Tool.Transform; vectorPick(400f, 300f + kotlin.math.sin(10 / 4.0).toFloat() * 120f, 80f)
})
