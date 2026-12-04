package com.silpa.app

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.silpa.core.design.SilpaTheme
import com.silpa.engine.ProjectStore
import com.silpa.feature.home.HomeScreen
import com.silpa.feature.studio.CURVED_PERSPECTIVE
import com.silpa.feature.studio.Panel
import com.silpa.feature.studio.StudioScreen
import com.silpa.feature.studio.StudioViewModel
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/** Audit shots for v1.5 screens and stress cases (light theme, large text, landscape, foldable). */
abstract class Audit2(private val name: String, private val dark: Boolean = true, private val fontScale: Float = 1f, private val setup: StudioViewModel.() -> Unit) : ShotBase() {
    @Test fun shot() {
        val id = sampleProject()
        lateinit var vm: StudioViewModel
        compose.setContent {
            val d = LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                SilpaTheme(darkTheme = dark) { vm = androidx.lifecycle.viewmodel.compose.viewModel(); StudioScreen(id, onBack = {}, vm = vm) }
            }
        }
        compose.waitUntil(20_000) { vm.doc != null }
        compose.runOnIdle { vm.setup() }
        compose.waitForIdle(); Thread.sleep(1200); compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/audit/$name.png")
    }
}

abstract class HomeAudit(private val name: String, private val dark: Boolean = true, private val fontScale: Float = 1f, private val trash: Boolean = false) : ShotBase() {
    @Test fun shot() {
        val id = sampleProject()
        if (trash) { val s = ProjectStore(File(compose.activity.filesDir, "projects")); sampleProject(); s.moveToTrash(id) }
        compose.setContent {
            val d = LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                SilpaTheme(darkTheme = dark) { HomeScreen(brandMark = R.drawable.silpa_mark, onOpenProject = {}) }
            }
        }
        compose.waitForIdle(); Thread.sleep(800); compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/audit/$name.png")
    }
}

@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B01CurvedGuides : Audit2("b01_curved_guides", setup = { setPerspective(CURVED_PERSPECTIVE); actionsTab = 3; panel = Panel.Actions })
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B02CurvedCanvas : Audit2("b02_curved_canvas", setup = { setPerspective(CURVED_PERSPECTIVE) })
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B03Brushes : Audit2("b03_brush_library", setup = { saveCustomBrush(brush); panel = Panel.Brushes })
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B04Light : Audit2("b04_light_studio", dark = false, setup = {})
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B05LightLayers : Audit2("b05_light_layers", dark = false, setup = { panel = Panel.Layers })
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B06BigText : Audit2("b06_bigtext_studio", fontScale = 1.5f, setup = {})
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B07BigTextBrushEditor : Audit2("b07_bigtext_brush_editor", fontScale = 1.5f, setup = { panel = Panel.BrushStudio })
@Config(qualifiers = "w640dp-h360dp-xxhdpi") class B08Landscape : Audit2("b08_landscape_studio", setup = {})
@Config(qualifiers = "w640dp-h360dp-xxhdpi") class B09LandscapePanel : Audit2("b09_landscape_layers", setup = { panel = Panel.Layers })
@Config(qualifiers = "w673dp-h841dp-xhdpi") class B10Foldable : Audit2("b10_foldable_studio", setup = { panel = Panel.Color })
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B11Selection : Audit2("b11_selection_bar", setup = { tool = com.silpa.feature.studio.Tool.Select; selectAll() })
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class B12Export : Audit2("b12_export_anim", setup = { setAnimation(doc!!.animation.copy(enabled = true)); actionsTab = 6; panel = Panel.Actions })

@Config(qualifiers = "w360dp-h640dp-xxhdpi") class H01Home : HomeAudit("h01_home")
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class H02HomeTrash : HomeAudit("h02_home_trash", trash = true)
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class H03HomeLight : HomeAudit("h03_home_light", dark = false)
@Config(qualifiers = "w360dp-h640dp-xxhdpi") class H04HomeBigText : HomeAudit("h04_home_bigtext", fontScale = 1.5f)
@Config(qualifiers = "w640dp-h360dp-xxhdpi") class H05HomeLandscape : HomeAudit("h05_home_landscape")
