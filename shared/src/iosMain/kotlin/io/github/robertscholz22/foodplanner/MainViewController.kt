package io.github.robertscholz22.foodplanner

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.window.ComposeUIViewController
import io.github.robertscholz22.foodplanner.data.openDatabase
import io.github.robertscholz22.foodplanner.ui.FoodPlannerRoot
import platform.UIKit.UIViewController

private val graph by lazy { AppGraph(openDatabase()) }

/** Called from Swift. A tap outside a text field closes the keyboard: the number pad has no return key. */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController {
    val focus = LocalFocusManager.current
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }) { FoodPlannerRoot(graph) }
}
