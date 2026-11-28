package io.github.nghorbani.ledbadge.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.nghorbani.ledbadge.core.BadgeBlocks
import io.github.nghorbani.ledbadge.core.BadgeProtocol
import java.nio.ByteBuffer
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** What the user sees when a send cannot finish: the cause first, then what to do. */
sealed class SendError(val text: String) {
    data object NoUsbHost : SendError("This phone can't run USB devices.")
    data object NotFound : SendError("No badge found. Check the OTG cable and switch the badge on.")
    data object PermissionDenied : SendError("Android did not allow access to the badge.")
    data object OpenFailed : SendError("Couldn't open the badge. Unplug it, plug it in again and retry.")
    data object ClaimFailed :
        SendError("Android didn't hand over the badge. Close other apps that use USB devices, plug the badge in again and retry.")
    data class SeveralBadges(val count: Int) :
        SendError("$count badges are plugged in. Keep only the one to send to and try again.")
    data class WriteFailed(val block: Int, val total: Int) :
        SendError("The transfer stopped at block $block of $total. Plug the badge in again and send again.")
    data object Unplugged : SendError("The badge was unplugged during the transfer.")
    data class InvalidBuffer(val reason: String) : SendError("This content can't be sent: $reason.")
}

sealed interface SendResult {
    data class Sent(val blocks: Int, val viaSetReport: Boolean) : SendResult
    data class Error(val error: SendError) : SendResult
}

/** Finds the badge, gets permission, claims its HID interface and writes a buffer to it. */
class BadgeUsb(private val context: Context) {
    private val manager: UsbManager? = context.getSystemService(UsbManager::class.java)

    fun hasUsbHost(): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)

    fun findBadge(): UsbDevice? = manager?.deviceList?.values?.firstOrNull(::isBadge)

    /** [trace] records every block, the detach time and any replies, for the USB test screen. */
    suspend fun send(
        buffer: ByteArray,
        trace: SendTrace = SendTrace(SendOptions()),
        onProgress: (sent: Int, total: Int) -> Unit,
    ): SendResult {
        val usb = manager
        if (!hasUsbHost() || usb == null) return SendResult.Error(SendError.NoUsbHost)
        val blocks = try {
            BadgeBlocks.split(buffer)
        } catch (e: IllegalArgumentException) {
            return SendResult.Error(SendError.InvalidBuffer(e.message ?: "bad buffer"))
        }
        // Never guess which of several badges to overwrite.
        val badges = usb.deviceList.values.filter(::isBadge)
        if (badges.size > 1) return SendResult.Error(SendError.SeveralBadges(badges.size))
        val device = badges.firstOrNull() ?: return SendResult.Error(SendError.NotFound)
        if (!usb.hasPermission(device) && !requestPermission(usb, device)) {
            // Unplugging the badge while Android asks also closes the dialog with a "no".
            return SendResult.Error(if (isAttached(usb, device)) SendError.PermissionDenied else SendError.NotFound)
        }
        if (!isAttached(usb, device)) return SendResult.Error(SendError.NotFound)
        // Closing the screen cancels the scope; the writer stops before the next block.
        return withContext(Dispatchers.IO) { writeTo(usb, device, blocks, trace, { ensureActive() }, onProgress) }
    }

    private fun isAttached(usb: UsbManager, device: UsbDevice): Boolean = usb.deviceList.containsKey(device.deviceName)

    private fun writeTo(
        usb: UsbManager,
        device: UsbDevice,
        blocks: List<ByteArray>,
        trace: SendTrace,
        ensureActive: () -> Unit,
        onProgress: (Int, Int) -> Unit,
    ): SendResult {
        val unplugged = AtomicBoolean(false)
        val detachReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val gone = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                if ((gone == null || gone.deviceName == device.deviceName) && !unplugged.getAndSet(true)) trace.detached()
            }
        }
        ContextCompat.registerReceiver(
            context, detachReceiver, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        try {
            val connection = when (val opened = AndroidBadgeConnection.open(usb, device)) {
                is OpenResult.Opened -> opened.connection
                OpenResult.OpenFailed -> return SendResult.Error(SendError.OpenFailed)
                OpenResult.ClaimFailed ->
                    return SendResult.Error(if (unplugged.get()) SendError.Unplugged else SendError.ClaimFailed)
            }
            val outcome = BadgeWriter.write(
                blocks, connection, trace,
                isUnplugged = unplugged::get, ensureActive = ensureActive, onProgress = onProgress,
            )
            if (outcome is WriteOutcome.Failed) {
                BadgeWriter.awaitDetach(isUnplugged = unplugged::get, trace = trace, ensureActive = ensureActive)
            }
            return when (outcome) {
                is WriteOutcome.Done -> SendResult.Sent(outcome.blocks, outcome.viaSetReport)
                is WriteOutcome.Failed -> SendResult.Error(SendError.WriteFailed(outcome.block, outcome.total))
                WriteOutcome.Unplugged -> SendResult.Error(SendError.Unplugged)
            }
        } finally {
            context.unregisterReceiver(detachReceiver)
        }
    }

    private suspend fun requestPermission(usb: UsbManager, device: UsbDevice): Boolean =
        suspendCancellableCoroutine { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // A cancelled wait may already have unregistered this receiver.
                    runCatching { context.unregisterReceiver(this) }
                    if (cont.isActive) cont.resume(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                }
            }
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(ACTION_USB_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
            // The system fills in the result extras, so the intent must be mutable; an explicit
            // package keeps it safe on Android 14 and later.
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            usb.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags))
        }

    companion object {
        private const val ACTION_USB_PERMISSION = "io.github.nghorbani.ledbadge.USB_PERMISSION"

        fun isBadge(device: UsbDevice): Boolean =
            device.vendorId == BadgeProtocol.VENDOR_ID && device.productId == BadgeProtocol.PRODUCT_ID
    }
}

sealed interface OpenResult {
    data class Opened(val connection: AndroidBadgeConnection) : OpenResult
    data object OpenFailed : OpenResult
    data object ClaimFailed : OpenResult
}

/** [BadgeConnection] on the badge's interface 0, detaching the kernel's HID driver if needed. */
class AndroidBadgeConnection private constructor(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val outEndpoint: UsbEndpoint?,
    private val inEndpoint: UsbEndpoint?,
) : BadgeConnection {
    override val hasOutEndpoint: Boolean get() = outEndpoint != null
    override val hasInEndpoint: Boolean get() = inEndpoint != null

    // Threading: one thread writes (bulkTransfer or controlTransfer) while one reader thread
    // queues and waits for the IN request; only that thread calls requestWait, as Android
    // requires. Android's own USB MIDI code splits a connection the same way.
    // One request on the IN endpoint, queued again after each reply, like the HID driver's read.
    @Volatile
    private var inRequest: UsbRequest? = null
    private val inBuffer: ByteBuffer = ByteBuffer.allocateDirect(inEndpoint?.maxPacketSize ?: 0)

    // bulkTransfer also drives interrupt endpoints on Android (usbfs picks the transfer type).
    override fun writeToEndpoint(block: ByteArray, timeoutMs: Int): Int =
        connection.bulkTransfer(outEndpoint, block, block.size, timeoutMs)

    override fun writeSetReport(block: ByteArray, timeoutMs: Int): Int =
        connection.controlTransfer(
            REQUEST_TYPE_CLASS_INTERFACE_OUT, HID_SET_REPORT, OUTPUT_REPORT_0, usbInterface.id,
            block, block.size, timeoutMs,
        )

    override fun queueRead(): Boolean {
        val endpoint = inEndpoint ?: return false
        val request = inRequest ?: UsbRequest().let { fresh ->
            if (!fresh.initialize(connection, endpoint)) {
                fresh.close()
                return false
            }
            fresh.also { inRequest = it }
        }
        inBuffer.clear()
        return request.queue(inBuffer)
    }

    override fun awaitRead(timeoutMs: Long): ReadResult {
        val done = try {
            connection.requestWait(timeoutMs)
        } catch (e: TimeoutException) {
            return ReadResult.Timeout
        }
        if (done == null || done !== inRequest) return ReadResult.Failed
        // A finished IN request leaves the buffer's position at the number of bytes received.
        val bytes = ByteArray(inBuffer.position())
        inBuffer.flip()
        inBuffer.get(bytes)
        return ReadResult.Reply(bytes)
    }

    override fun cancelRead() {
        inRequest?.cancel()
    }

    override fun close() {
        inRequest?.let {
            it.cancel()
            it.close()
        }
        connection.releaseInterface(usbInterface)
        connection.close()
    }

    companion object {
        private const val REQUEST_TYPE_CLASS_INTERFACE_OUT = 0x21
        private const val HID_SET_REPORT = 0x09
        private const val OUTPUT_REPORT_0 = 0x0200

        fun open(usb: UsbManager, device: UsbDevice): OpenResult {
            // A badge without interfaces has not finished connecting; there is nothing to claim.
            if (device.interfaceCount == 0) return OpenResult.OpenFailed
            val usbInterface = (0 until device.interfaceCount).map(device::getInterface).firstOrNull { it.id == 0 }
                ?: device.getInterface(0)
            val connection = usb.openDevice(device) ?: return OpenResult.OpenFailed
            if (!connection.claimInterface(usbInterface, true)) {
                connection.close()
                return OpenResult.ClaimFailed
            }
            val endpoints = (0 until usbInterface.endpointCount).map(usbInterface::getEndpoint).filter {
                it.type == UsbConstants.USB_ENDPOINT_XFER_INT || it.type == UsbConstants.USB_ENDPOINT_XFER_BULK
            }
            val out = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
            val inbound = endpoints.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
            return OpenResult.Opened(AndroidBadgeConnection(connection, usbInterface, out, inbound))
        }
    }
}
