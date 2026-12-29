package io.github.robertscholz22.foodplanner.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.robertscholz22.foodplanner.platform.IosScanner

/** A full-screen camera view; not offered where there is no camera (the simulator). */
@Composable
actual fun rememberBarcodeScanner(onResult: (String?) -> Unit): (() -> Unit)? {
    if (!IosScanner.isPresent) return null
    val result by rememberUpdatedState(onResult)
    var open by remember { mutableStateOf(false) }
    if (open) Dialog({ open = false; result(null) }, DialogProperties(usePlatformDefaultWidth = false)) {
        var allowed by remember { mutableStateOf<Boolean?>(null) }
        LaunchedEffect(Unit) { allowed = IosScanner.requestAccess() }
        Surface(Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                    when (allowed) {
                        true -> {
                            val scanner = remember {
                                IosScanner { code ->
                                    if (open) {
                                        open = false
                                        result(code)
                                    }
                                }
                            }
                            DisposableEffect(Unit) {
                                scanner.start()
                                onDispose { scanner.stop() }
                            }
                            UIKitView(factory = { scanner.view }, modifier = Modifier.fillMaxSize())
                        }
                        false -> Text(
                            "Allow the camera in Settings › Food Planner, or type the barcode number into the search field.",
                            Modifier.padding(32.dp), style = MaterialTheme.typography.bodyLarge,
                        )
                        null -> Unit
                    }
                }
                Button({ open = false; result(null) }, Modifier.padding(24.dp).navigationBarsPadding()) { Text("Cancel") }
            }
        }
    }
    return { open = true }
}
