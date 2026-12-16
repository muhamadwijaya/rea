package com.filatune.k2.ui.viewer

import java.nio.Buffer

/**
 * Subset OpenGL ES 2.0 yang dipakai viewer. Dipisah dari android.opengl agar inti renderer
 * murni Kotlin/JVM dan bisa diuji dengan konteks GL desktop (mis. Mesa tanpa layar).
 */
interface Gl {
    fun createShader(type: Int): Int
    fun shaderSource(shader: Int, source: String)
    fun compileShader(shader: Int)
    fun shaderCompiled(shader: Int): Boolean
    fun shaderInfoLog(shader: Int): String
    fun deleteShader(shader: Int)
    fun createProgram(): Int
    fun attachShader(program: Int, shader: Int)
    fun bindAttribLocation(program: Int, index: Int, name: String)
    fun linkProgram(program: Int)
    fun programLinked(program: Int): Boolean
    fun programInfoLog(program: Int): String
    fun deleteProgram(program: Int)
    fun useProgram(program: Int)
    fun uniformLocation(program: Int, name: String): Int
    fun uniformMatrix4(location: Int, m: FloatArray)
    fun uniformMatrix3(location: Int, m: FloatArray)
    fun uniform1f(location: Int, x: Float)
    fun uniform2f(location: Int, x: Float, y: Float)
    fun uniform3f(location: Int, x: Float, y: Float, z: Float)
    fun uniform4f(location: Int, x: Float, y: Float, z: Float, w: Float)
    fun genBuffer(): Int
    fun deleteBuffer(buffer: Int)
    fun bindBuffer(target: Int, buffer: Int)
    fun bufferData(target: Int, sizeBytes: Int, data: Buffer, usage: Int)
    fun enableVertexAttribArray(index: Int)
    fun disableVertexAttribArray(index: Int)
    fun vertexAttribPointer(index: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int)
    fun drawArrays(mode: Int, first: Int, count: Int)
    fun viewport(x: Int, y: Int, width: Int, height: Int)
    fun clearColor(r: Float, g: Float, b: Float, a: Float)
    fun clear(mask: Int)
    fun enable(cap: Int)
    fun disable(cap: Int)
    fun depthFunc(func: Int)
    fun depthMask(write: Boolean)
    fun blendFunc(src: Int, dst: Int)
    fun lineWidth(width: Float)
    /** [min, max] lebar garis yang didukung perangkat. */
    fun lineWidthRange(): FloatArray
    fun error(): Int
}

/** Konstanta GL standar (nilai sama di semua implementasi). */
object GL {
    const val NO_ERROR = 0
    const val OUT_OF_MEMORY = 0x0505
    const val POINTS = 0x0000
    const val LINES = 0x0001
    const val TRIANGLES = 0x0004
    const val DEPTH_BUFFER_BIT = 0x00000100
    const val COLOR_BUFFER_BIT = 0x00004000
    const val LEQUAL = 0x0203
    const val LESS = 0x0201
    const val SRC_ALPHA = 0x0302
    const val ONE_MINUS_SRC_ALPHA = 0x0303
    const val CULL_FACE = 0x0B44
    const val DEPTH_TEST = 0x0B71
    const val BLEND = 0x0BE2
    const val BYTE = 0x1400
    const val UNSIGNED_BYTE = 0x1401
    const val SHORT = 0x1402
    const val UNSIGNED_SHORT = 0x1403
    const val FLOAT = 0x1406
    const val ALIASED_LINE_WIDTH_RANGE = 0x846E
    const val ARRAY_BUFFER = 0x8892
    const val STATIC_DRAW = 0x88E4
    const val DYNAMIC_DRAW = 0x88E8
    const val FRAGMENT_SHADER = 0x8B30
    const val VERTEX_SHADER = 0x8B31
    const val COMPILE_STATUS = 0x8B81
    const val LINK_STATUS = 0x8B82
}
