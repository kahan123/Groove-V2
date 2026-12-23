package com.groove.music.player

data class HeadphoneTargetCurve(
    val modelName: String,
    val matchTokens: List<String>,
    val tenBandDb: List<Float>, // 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k
)

/**
 * Curated Harman-target 10-band Auto-EQ catalog matching Bluetooth & DAC headphone models automatically.
 */
object HeadphoneCurveCatalog {

    val allCurves = listOf(
        HeadphoneTargetCurve(
            modelName = "Samsung Galaxy Buds3 Pro",
            matchTokens = listOf("buds3", "buds 3", "galaxy buds"),
            tenBandDb = listOf(2.2f, 1.5f, -0.5f, -1.2f, 0.2f, 1.4f, 2.5f, 1.2f, -1.5f, 0.8f),
        ),
        HeadphoneTargetCurve(
            modelName = "Sony WH-1000XM5",
            matchTokens = listOf("wh-1000xm5", "xm5", "sony"),
            tenBandDb = listOf(-1.8f, -2.5f, -3.2f, -1.5f, 0.6f, 2.0f, 3.2f, 4.1f, 2.5f, 1.8f),
        ),
        HeadphoneTargetCurve(
            modelName = "Apple AirPods Pro 2",
            matchTokens = listOf("airpods", "pods pro"),
            tenBandDb = listOf(2.0f, 1.4f, 0.0f, -0.8f, 0.4f, 1.2f, 1.8f, 0.5f, -0.8f, 1.4f),
        ),
        HeadphoneTargetCurve(
            modelName = "Nothing Ear / CMF Buds",
            matchTokens = listOf("nothing ear", "cmf", "ear ("),
            tenBandDb = listOf(-1.0f, -1.5f, -1.8f, -0.5f, 1.2f, 2.2f, 2.8f, 1.6f, -1.0f, 1.0f),
        ),
        HeadphoneTargetCurve(
            modelName = "OnePlus / Oppo Enco Buds",
            matchTokens = listOf("oneplus", "enco", "nord buds"),
            tenBandDb = listOf(-1.5f, -2.0f, -1.6f, 0.0f, 1.5f, 2.4f, 3.0f, 2.0f, -0.5f, 1.2f),
        ),
        HeadphoneTargetCurve(
            modelName = "Bose QuietComfort Ultra",
            matchTokens = listOf("bose", "quietcomfort", "qc "),
            tenBandDb = listOf(-2.0f, -2.2f, -1.2f, 0.4f, 1.0f, 1.8f, 2.4f, 3.0f, 1.2f, 0.8f),
        ),
        HeadphoneTargetCurve(
            modelName = "Sennheiser Momentum / HD Series",
            matchTokens = listOf("sennheiser", "momentum", "hd 6"),
            tenBandDb = listOf(3.0f, 2.2f, 0.5f, -0.6f, 0.0f, 0.8f, 1.5f, 2.0f, 1.2f, 1.6f),
        ),
        HeadphoneTargetCurve(
            modelName = "JBL Tune / Live Bluetooth",
            matchTokens = listOf("jbl", "tune", "live "),
            tenBandDb = listOf(-2.2f, -2.6f, -1.8f, 0.0f, 1.6f, 2.6f, 2.8f, 1.5f, -1.2f, 0.6f),
        ),
        HeadphoneTargetCurve(
            modelName = "Studio Harman Reference (Generic)",
            matchTokens = listOf("wired", "usb", "dac", "headset", "bluetooth"),
            tenBandDb = listOf(2.4f, 2.0f, 0.4f, -0.8f, 0.0f, 1.0f, 2.2f, 2.6f, 1.6f, 1.2f),
        ),
    )

    fun matchDevice(deviceName: String?): HeadphoneTargetCurve? {
        if (deviceName.isNullOrBlank()) return null
        val lower = deviceName.lowercase()
        return allCurves.firstOrNull { curve ->
            curve.matchTokens.any { token -> lower.contains(token) }
        }
    }
}
