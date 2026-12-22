package com.rayneodex.usb

import android.hardware.usb.UsbDevice

/** Occhiali di cui si sa leggere il sensore. [imu] = interfaccia USB del sensore, -1 = quella con l'endpoint 0x81. */
enum class GlassesModel(val label: String, val vid: Int, val pid: Int, val imu: Int, val xreal: Boolean = true) {
    RAYNEO_AIR_4_PRO("RayNeo Air 4 Pro", 0x1BBB, 0xAF50, -1, xreal = false),
    XREAL_AIR("XREAL Air", 0x3318, 0x0424, 3),
    XREAL_AIR_2("XREAL Air 2", 0x3318, 0x0428, 3),
    XREAL_AIR_2_PRO("XREAL Air 2 Pro", 0x3318, 0x0432, 3),
    ;

    companion object {
        fun of(vid: Int, pid: Int) = entries.firstOrNull { it.vid == vid && it.pid == pid }
        fun of(d: UsbDevice?) = d?.let { of(it.vendorId, it.productId) }
    }
}
