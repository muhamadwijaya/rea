package id.studio3d.app.agents

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind

/** Menurunkan JSON Schema untuk structured output langsung dari data class, supaya keduanya tidak bisa berbeda. */
@OptIn(ExperimentalSerializationApi::class)
fun jsonSchemaOf(d: SerialDescriptor): Map<String, Any> = when (d.kind) {
    PrimitiveKind.STRING -> mapOf("type" to "string")
    PrimitiveKind.INT, PrimitiveKind.LONG -> mapOf("type" to "integer")
    PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE -> mapOf("type" to "number")
    PrimitiveKind.BOOLEAN -> mapOf("type" to "boolean")
    SerialKind.ENUM -> mapOf("type" to "string", "enum" to (0 until d.elementsCount).map(d::getElementName))
    StructureKind.LIST -> mapOf("type" to "array", "items" to jsonSchemaOf(d.getElementDescriptor(0)))
    StructureKind.CLASS -> {
        val names = (0 until d.elementsCount).map(d::getElementName)
        mapOf(
            "type" to "object",
            "properties" to names.withIndex().associate { (i, n) -> n to jsonSchemaOf(d.getElementDescriptor(i)) },
            "required" to names,
            "additionalProperties" to false,
        )
    }
    else -> error("Tipe ${d.serialName} tidak didukung untuk structured output")
}
