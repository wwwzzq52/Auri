package com.example.calmbuds.bluetooth

import android.bluetooth.le.ScanRecord
import android.os.ParcelUuid
import java.util.UUID

/**
 * Parsed independent Left / Right / Case battery snapshot from passive BLE advertisements
 * (Apple Continuity Proximity Pairing 0x004C & Google Fast Pair 0xFE2C).
 */
data class ParsedBleBattery(
    val leftPercent: Int?,
    val rightPercent: Int?,
    val casePercent: Int?,
    val leftCharging: Boolean? = null,
    val rightCharging: Boolean? = null,
    val caseCharging: Boolean? = null,
    val protocolLabel: String
)

object BluetoothBatteryAdvParser {

    private const val APPLE_COMPANY_ID = 0x004C
    private val FAST_PAIR_SERVICE_UUID = ParcelUuid(UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb"))

    fun parse(record: ScanRecord?): ParsedBleBattery? {
        if (record == null) return null
        parseAppleProximityPairing(record)?.let { return it }
        parseGoogleFastPair(record)?.let { return it }
        return null
    }

    /**
     * Parses Apple AirPods / Beats Proximity Pairing BLE Manufacturer Data (Company ID 0x004C):
     * Header bytes [0]=0x07, [1]=0x19 (25 bytes payload), total 27 bytes.
     * Nibbles in bytes [6] (L/R), [7] (Case & Charging), bit 5 of byte [5] indicates L/R swap.
     */
    private fun parseAppleProximityPairing(record: ScanRecord): ParsedBleBattery? {
        val data = record.getManufacturerSpecificData(APPLE_COMPANY_ID) ?: return null
        if (data.size < 10) return null
        val type = data[0].toInt() and 0xFF
        val len = data[1].toInt() and 0xFF
        if (type != 0x07 || len < 0x13) return null

        val status = data[5].toInt() and 0xFF
        val flipped = (status and 0x20) == 0 // Bit 5: 0 = left is primary nibble, 1 = flipped

        val batLR = data[6].toInt() and 0xFF
        val batCaseCharge = data[7].toInt() and 0xFF

        val nibbleLow = batLR and 0x0F
        val nibbleHigh = (batLR shr 4) and 0x0F
        val rawLeft = if (flipped) nibbleHigh else nibbleLow
        val rawRight = if (flipped) nibbleLow else nibbleHigh
        val rawCase = batCaseCharge and 0x0F

        val chargeFlags = (batCaseCharge shr 4) and 0x0F
        val leftChg = if (flipped) (chargeFlags and 0x02) != 0 else (chargeFlags and 0x01) != 0
        val rightChg = if (flipped) (chargeFlags and 0x01) != 0 else (chargeFlags and 0x02) != 0
        val caseChg = (chargeFlags and 0x04) != 0

        fun decodeAppleNibble(n: Int): Int? = when {
            n in 0..10 -> (n * 10).coerceIn(0, 100)
            else -> null // 0x0F = disconnected / unknown
        }

        val l = decodeAppleNibble(rawLeft)
        val r = decodeAppleNibble(rawRight)
        val c = decodeAppleNibble(rawCase)
        if (l == null && r == null && c == null) return null

        return ParsedBleBattery(
            leftPercent = l,
            rightPercent = r,
            casePercent = c,
            leftCharging = if (l != null) leftChg else null,
            rightCharging = if (r != null) rightChg else null,
            caseCharging = if (c != null) caseChg else null,
            protocolLabel = "Apple BLE 广播"
        )
    }

    /**
     * Parses Google Fast Pair (Service UUID 0xFE2C) Account Key Filter + Battery Data TLV.
     * Battery TLV type = 0x3 (show UI) or 0x4 (hide UI), length = 3 bytes: [Left, Right, Case].
     * Each byte: bit 7 = charging, bits 0..6 = 0..100 (127 = unknown).
     */
    private fun parseGoogleFastPair(record: ScanRecord): ParsedBleBattery? {
        val data = record.getServiceData(FAST_PAIR_SERVICE_UUID) ?: return null
        if (data.size < 5) return null
        // Account data frame starts with flags byte (version bits 4..7 == 0)
        var idx = 1
        while (idx < data.size) {
            val header = data[idx].toInt() and 0xFF
            val fieldLen = (header shr 4) and 0x0F
            val fieldType = header and 0x0F
            idx++
            if (idx + fieldLen > data.size) break
            if ((fieldType == 0x03 || fieldType == 0x04) && fieldLen >= 3) {
                fun decodeFpByte(b: Int): Pair<Int?, Boolean?> {
                    val v = b and 0x7F
                    val chg = (b and 0x80) != 0
                    return if (v in 0..100) v to chg else null to null
                }
                val (l, lChg) = decodeFpByte(data[idx].toInt() and 0xFF)
                val (r, rChg) = decodeFpByte(data[idx + 1].toInt() and 0xFF)
                val (c, cChg) = decodeFpByte(data[idx + 2].toInt() and 0xFF)
                if (l != null || r != null || c != null) {
                    return ParsedBleBattery(
                        leftPercent = l,
                        rightPercent = r,
                        casePercent = c,
                        leftCharging = lChg,
                        rightCharging = rChg,
                        caseCharging = cChg,
                        protocolLabel = "Fast Pair BLE"
                    )
                }
            }
            idx += fieldLen
        }
        return null
    }
}
