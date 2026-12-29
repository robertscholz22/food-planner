package io.github.robertscholz22.foodplanner.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Google's own scanner screen; the app needs no camera permission for it. */
@Composable
actual fun rememberBarcodeScanner(onResult: (String?) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val result by rememberUpdatedState(onResult)
    return remember(context) {
        {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .build()
            GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { result(it.rawValue) }
                .addOnCanceledListener { result(null) }
                .addOnFailureListener { result(null) }
        }
    }
}
