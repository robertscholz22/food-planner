package io.github.robertscholz22.foodplanner.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFoundation.*
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume

/** The phone's camera reporting EAN/UPC codes; the barcode half of MyHealth's IosCamera. */
@OptIn(ExperimentalForeignApi::class)
class IosScanner(onBarcode: (String) -> Unit) {
    private val session = AVCaptureSession()
    private val output = AVCaptureMetadataOutput()
    private val delegate = Delegate(onBarcode)

    val view: UIView = PreviewView(AVCaptureVideoPreviewLayer(session = session).apply { videoGravity = AVLayerVideoGravityResizeAspectFill })

    fun start() {
        val camera = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) ?: return
        val input = AVCaptureDeviceInput.deviceInputWithDevice(camera, error = null) ?: return
        session.beginConfiguration()
        if (session.canAddInput(input)) session.addInput(input)
        if (session.canAddOutput(output)) {
            session.addOutput(output)
            output.setMetadataObjectsDelegate(delegate, dispatch_get_main_queue())
            output.metadataObjectTypes = listOf(AVMetadataObjectTypeEAN13Code, AVMetadataObjectTypeEAN8Code, AVMetadataObjectTypeUPCECode)
                .filter { it in output.availableMetadataObjectTypes }
        }
        session.commitConfiguration()
        // startRunning blocks until the camera is up, so not on the main thread.
        dispatch_async(dispatch_get_global_queue(0, 0u)) { session.startRunning() }
    }

    fun stop() = dispatch_async(dispatch_get_global_queue(0, 0u)) { session.stopRunning() }

    private class PreviewView(private val preview: AVCaptureVideoPreviewLayer) : UIView(frame = CGRectZero.readValue()) {
        init {
            layer.addSublayer(preview)
        }

        override fun layoutSubviews() {
            super.layoutSubviews()
            preview.frame = bounds
        }
    }

    private class Delegate(private val onCode: (String) -> Unit) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
        override fun captureOutput(output: AVCaptureOutput, didOutputMetadataObjects: List<*>, fromConnection: AVCaptureConnection) {
            didOutputMetadataObjects.filterIsInstance<AVMetadataMachineReadableCodeObject>().firstNotNullOfOrNull { it.stringValue }?.let(onCode)
        }
    }

    companion object {
        val isPresent: Boolean get() = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) != null

        suspend fun requestAccess(): Boolean = suspendCancellableCoroutine { cont ->
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                dispatch_async(dispatch_get_main_queue()) { cont.resume(granted) }
            }
        }
    }
}
