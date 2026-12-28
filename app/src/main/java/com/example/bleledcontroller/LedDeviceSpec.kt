package com.example.bleledcontroller

import java.util.UUID

enum class LedProtocol {
    LED_DMX_CAR,    // アイライン(LEDDMX) / 内装アンビエント(LEDCAR)
    ATW_PDL,        // アンビエント上段(ATW-PDL)
    COLOURFUL_DMX,  // イカリング(colourful-DMX)
    ELK_BLEDDM      // 星空マット(ELK-BLEDDM)
}

data class LedDeviceSpec(
    val id: String,
    val displayName: String,
    val nameKeyword: String,
    val protocol: LedProtocol,
    val writeCharUuid: UUID,
    val writeWithoutResponse: Boolean
) {
    companion object {
        val FFE1: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
        val FFF3: UUID = UUID.fromString("0000fff3-0000-1000-8000-00805f9b34fb")

        val TARGETS = listOf(
            LedDeviceSpec(
                id = "eyeline",
                displayName = "アイライン",
                nameKeyword = "LEDDMX",
                protocol = LedProtocol.LED_DMX_CAR,
                writeCharUuid = FFE1,
                writeWithoutResponse = true
            ),
            LedDeviceSpec(
                id = "ambient_main",
                displayName = "内装アンビエント",
                nameKeyword = "LEDCAR",
                protocol = LedProtocol.LED_DMX_CAR,
                writeCharUuid = FFE1,
                writeWithoutResponse = true
            ),
            LedDeviceSpec(
                id = "ambient_upper",
                displayName = "アンビエント上段",
                nameKeyword = "ATW-PDL",
                protocol = LedProtocol.ATW_PDL,
                writeCharUuid = FFE1,
                writeWithoutResponse = true
            ),
            LedDeviceSpec(
                id = "angel_eye",
                displayName = "イカリング",
                nameKeyword = "colourful-DMX",
                protocol = LedProtocol.COLOURFUL_DMX,
                writeCharUuid = FFF3,
                writeWithoutResponse = true
            ),
            LedDeviceSpec(
                id = "star_mat",
                displayName = "星空マット",
                nameKeyword = "ELK-BLEDDM",
                protocol = LedProtocol.ELK_BLEDDM,
                writeCharUuid = FFF3,
                writeWithoutResponse = false // 応答あり
            )
        )
    }

    fun initCommands(): List<ByteArray> = when (protocol) {
        LedProtocol.LED_DMX_CAR -> {
            val init = byteArrayOf(
                0x2A, 0x02, 0xA1.toByte(), 0x23, 0x45, 0x67, 0x95.toByte(), 0x00, 0xAF.toByte()
            )
            listOf(init, init)
        }
        else -> emptyList()
    }

    fun colorCommand(r: Int, g: Int, b: Int, seq: Int = 0): ByteArray {
        val rr = (r.coerceIn(0, 255)).toByte()
        val gg = (g.coerceIn(0, 255)).toByte()
        val bb = (b.coerceIn(0, 255)).toByte()

        return when (protocol) {
            LedProtocol.LED_DMX_CAR -> byteArrayOf(
                0x7B, 0xFF.toByte(), 0x07, rr, gg, bb, 0x00, 0xFF.toByte(), 0xBF.toByte()
            )
            LedProtocol.ATW_PDL -> {
                val hex = String.format("%02X%02X%02X", r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
                "<06$hex>".toByteArray(Charsets.US_ASCII)
            }
            LedProtocol.COLOURFUL_DMX -> {
                val s = (seq and 0xFF)
                val base = intArrayOf(
                    0x11, 0xEE, s, 0x00, 0x0C, 0x02, 0x01,
                    r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255), 0x5A
                )
                val chk = base.sum() and 0xFF
                ByteArray(base.size + 1) { i ->
                    if (i < base.size) base[i].toByte() else chk.toByte()
                }
            }
            LedProtocol.ELK_BLEDDM -> byteArrayOf(
                0x7E, 0x00, 0x05, 0x03, rr, gg, bb, 0x00, 0xEF.toByte()
            )
        }
    }

    // Dedicated brightness commands captured from each vendor app (HCI, 2026-12-26).
    // Vendor apps keep color and brightness independent; scaling RGB alone stays dim.
    // The vendor color frame carries an output-channel byte (0/1/2 in
    // captures; the main unit has 3 outputs, 60x60x60 pixel points).
    // Sending only channel 0 left the foot lights on their old color.
    fun colorCommandForChannel(r: Int, g: Int, b: Int, channel: Int): ByteArray {
        return byteArrayOf(
            0x7B, 0xFF.toByte(), 0x07,
            r.coerceIn(0, 255).toByte(), g.coerceIn(0, 255).toByte(), b.coerceIn(0, 255).toByte(),
            channel.toByte(), 0xFF.toByte(), 0xBF.toByte()
        )
    }

    // Vendor Welcome / Cancel Welcome, captured from LED LAMP 2026-12-27.
    // Register (Welcome tap) = value 0x00, Cancel = 0x01, by tap order.
    fun welcomeRegisterCommand(register: Boolean): ByteArray? {
        return when (protocol) {
            // Only the interior main (LEDCAR) has a vendor Welcome setting.
            // The eyeline (LEDDMX) has none (user-confirmed 2026-12-28), and
            // sending this frame to it is a suspect in its boot mode turning
            // rainbow, so it is excluded here.
            LedProtocol.LED_DMX_CAR -> if (id != "ambient_main") null else byteArrayOf(
                0x7E, 0xFF.toByte(), 0x12, if (register) 0x00 else 0x01,
                0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xEF.toByte()
            )
            // ATW upper: vendor welcome control captured 2026-12-27.
            // Settings "开启" side = <3001>, "关闭" = <3000> (user-confirmed).
            LedProtocol.ATW_PDL -> (if (register) "<3001>" else "<3000>").toByteArray(Charsets.US_ASCII)
            else -> null
        }
    }

    fun brightnessCommand(brightness: Int, seq: Int = 0): ByteArray {
        val br = brightness.coerceIn(0, 100)
        return when (protocol) {
            LedProtocol.LED_DMX_CAR -> byteArrayOf(
                0x7B, 0xFF.toByte(), 0x01, 0x20, br.toByte(), 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xBF.toByte()
            )
            LedProtocol.ATW_PDL -> {
                val level = (br * 9 + 50) / 100
                String.format("<02%04d>", level).toByteArray(Charsets.US_ASCII)
            }
            LedProtocol.COLOURFUL_DMX -> {
                val s = (seq and 0xFF)
                val base = intArrayOf(0x11, 0xEE, s, 0x00, 0x0A, 0x03, 0x01, br, 0x00)
                val chk = base.sum() and 0xFF
                ByteArray(base.size + 1) { i -> if (i < base.size) base[i].toByte() else chk.toByte() }
            }
            LedProtocol.ELK_BLEDDM -> byteArrayOf(
                0x7E, 0x04, 0x01, br.toByte(), 0x01, 0xFF.toByte(), 0xFF.toByte(), 0x00, 0xEF.toByte()
            )
        }
    }

    fun powerCommand(on: Boolean, lastR: Int, lastG: Int, lastB: Int, seq: Int = 0): ByteArray {
        return when (protocol) {
            LedProtocol.ATW_PDL -> (if (on) "<0701>" else "<0700>").toByteArray(Charsets.US_ASCII)
            else -> if (on) colorCommand(lastR, lastG, lastB, seq) else colorCommand(0, 0, 0, seq)
        }
    }
}
