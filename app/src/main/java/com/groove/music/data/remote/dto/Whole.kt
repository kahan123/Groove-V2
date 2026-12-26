package com.groove.music.data.remote.dto

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/*
 * Whole numbers, however they are written. A song playing at 0.84 speed is at "476759.4" ms on the server, and
 * a file on a PC can last "209370.61" ms. Reading those strictly made whole answers unreadable (and closed the app).
 */
private fun whole(decoder: Decoder): Long? {
    val p = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return null
    return (p as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.takeIf { d -> d.isFinite() }?.toLong() } ?: 0L
}

object WholeSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("groove.Whole", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeLong(value)
    override fun deserialize(decoder: Decoder): Long = whole(decoder) ?: decoder.decodeLong()
}

object CountSerializer : KSerializer<Int> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("groove.Count", PrimitiveKind.INT)
    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
    override fun deserialize(decoder: Decoder): Int = whole(decoder)?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt() ?: decoder.decodeInt()
}

typealias Whole = @Serializable(with = WholeSerializer::class) Long
typealias Count = @Serializable(with = CountSerializer::class) Int
