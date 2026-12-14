package com.mercury.yktwx

import com.mercury.yktwx.platform.PlatformContext
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreMotion.CMAttitudeReferenceFrameXArbitraryZVertical
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSOperationQueue

@OptIn(ExperimentalForeignApi::class)
internal actual class PaymentMotionObserver actual constructor(
    context: PlatformContext,
    private val onEvent: (PaymentTurnDetector.Event) -> Unit,
) {
    private val manager = CMMotionManager()
    private val detector = PaymentTurnDetector()
    private var running = false

    actual fun start(): Boolean {
        if (running) return true
        if (!manager.isDeviceMotionAvailable()) return false
        detector.reset()
        manager.deviceMotionUpdateInterval = 0.02
        running = true
        manager.startDeviceMotionUpdatesUsingReferenceFrame(
            referenceFrame = CMAttitudeReferenceFrameXArbitraryZVertical,
            toQueue = NSOperationQueue.mainQueue,
        ) { motion, _ ->
            if (!running || motion == null) return@startDeviceMotionUpdatesUsingReferenceFrame
            val (nx, ny, nz) = motion.attitude.rotationMatrix.useContents { Triple(m31, m32, m33) }
            val timestampMillis = (motion.timestamp * 1000.0).toLong()
            detector.sample(nx, ny, nz, timestampMillis)?.let(onEvent)
        }
        return true
    }

    actual fun stop() {
        if (running) {
            manager.stopDeviceMotionUpdates()
        }
        running = false
        detector.reset()
    }
}
