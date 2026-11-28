package io.github.nghorbani.ledbadge.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbEndpoint
import android.os.Build

/** A plain-text report of the phone and the badge's USB descriptors, for the first device test. */
object UsbDiagnostics {
    fun describe(usb: BadgeUsb, versionName: String): String = buildString {
        appendLine("Badge Studio $versionName")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("USB host support: ${if (usb.hasUsbHost()) "yes" else "no"}")
        val device = usb.findBadge()
        if (device == null) {
            appendLine("Badge: not found")
            return@buildString
        }
        appendLine("Badge: %04x:%04x at %s".format(device.vendorId, device.productId, device.deviceName))
        appendLine("Product: ${readable { device.manufacturerName }} / ${readable { device.productName }}")
        appendLine(
            "Device: class ${device.deviceClass} subclass ${device.deviceSubclass} protocol ${device.deviceProtocol}, " +
                "USB ${device.version}, ${device.configurationCount} configuration(s)",
        )
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            appendLine(
                "Interface ${intf.id}: class ${intf.interfaceClass} subclass ${intf.interfaceSubclass} " +
                    "protocol ${intf.interfaceProtocol}, ${intf.endpointCount} endpoint(s)",
            )
            for (e in 0 until intf.endpointCount) appendLine("  ${endpoint(intf.getEndpoint(e))}")
        }
    }

    private fun endpoint(e: UsbEndpoint): String {
        val type = when (e.type) {
            UsbConstants.USB_ENDPOINT_XFER_INT -> "interrupt"
            UsbConstants.USB_ENDPOINT_XFER_BULK -> "bulk"
            UsbConstants.USB_ENDPOINT_XFER_CONTROL -> "control"
            else -> "isochronous"
        }
        val dir = if (e.direction == UsbConstants.USB_DIR_OUT) "OUT" else "IN"
        return "endpoint 0x%02x %s %s, max packet %d, interval %d".format(e.address, type, dir, e.maxPacketSize, e.interval)
    }

    // Product strings need permission on newer Android versions.
    private fun readable(read: () -> String?): String =
        try {
            read() ?: "unknown"
        } catch (e: SecurityException) {
            "needs permission"
        }
}
