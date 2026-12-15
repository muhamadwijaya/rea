package com.filatune.k2.ui.viewer

import android.opengl.GLES20
import java.nio.Buffer

/** [Gl] di atas android.opengl.GLES20; hanya dipanggil dari thread GL. */
object AndroidGl : Gl {
    private val tmp = IntArray(1)
    private val range = FloatArray(2)

    override fun createShader(type: Int) = GLES20.glCreateShader(type)
    override fun shaderSource(shader: Int, source: String) = GLES20.glShaderSource(shader, source)
    override fun compileShader(shader: Int) = GLES20.glCompileShader(shader)
    override fun shaderCompiled(shader: Int): Boolean {
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, tmp, 0)
        return tmp[0] != 0
    }
    override fun shaderInfoLog(shader: Int): String = GLES20.glGetShaderInfoLog(shader) ?: ""
    override fun deleteShader(shader: Int) = GLES20.glDeleteShader(shader)
    override fun createProgram() = GLES20.glCreateProgram()
    override fun attachShader(program: Int, shader: Int) = GLES20.glAttachShader(program, shader)
    override fun bindAttribLocation(program: Int, index: Int, name: String) = GLES20.glBindAttribLocation(program, index, name)
    override fun linkProgram(program: Int) = GLES20.glLinkProgram(program)
    override fun programLinked(program: Int): Boolean {
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, tmp, 0)
        return tmp[0] != 0
    }
    override fun programInfoLog(program: Int): String = GLES20.glGetProgramInfoLog(program) ?: ""
    override fun deleteProgram(program: Int) = GLES20.glDeleteProgram(program)
    override fun useProgram(program: Int) = GLES20.glUseProgram(program)
    override fun uniformLocation(program: Int, name: String) = GLES20.glGetUniformLocation(program, name)
    override fun uniformMatrix4(location: Int, m: FloatArray) = GLES20.glUniformMatrix4fv(location, 1, false, m, 0)
    override fun uniformMatrix3(location: Int, m: FloatArray) = GLES20.glUniformMatrix3fv(location, 1, false, m, 0)
    override fun uniform1f(location: Int, x: Float) = GLES20.glUniform1f(location, x)
    override fun uniform2f(location: Int, x: Float, y: Float) = GLES20.glUniform2f(location, x, y)
    override fun uniform3f(location: Int, x: Float, y: Float, z: Float) = GLES20.glUniform3f(location, x, y, z)
    override fun uniform4f(location: Int, x: Float, y: Float, z: Float, w: Float) = GLES20.glUniform4f(location, x, y, z, w)
    override fun genBuffer(): Int {
        GLES20.glGenBuffers(1, tmp, 0)
        return tmp[0]
    }
    override fun deleteBuffer(buffer: Int) {
        tmp[0] = buffer
        GLES20.glDeleteBuffers(1, tmp, 0)
    }
    override fun bindBuffer(target: Int, buffer: Int) = GLES20.glBindBuffer(target, buffer)
    override fun bufferData(target: Int, sizeBytes: Int, data: Buffer, usage: Int) = GLES20.glBufferData(target, sizeBytes, data, usage)
    override fun enableVertexAttribArray(index: Int) = GLES20.glEnableVertexAttribArray(index)
    override fun disableVertexAttribArray(index: Int) = GLES20.glDisableVertexAttribArray(index)
    override fun vertexAttribPointer(index: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) =
        GLES20.glVertexAttribPointer(index, size, type, normalized, stride, offset)
    override fun drawArrays(mode: Int, first: Int, count: Int) = GLES20.glDrawArrays(mode, first, count)
    override fun viewport(x: Int, y: Int, width: Int, height: Int) = GLES20.glViewport(x, y, width, height)
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) = GLES20.glClearColor(r, g, b, a)
    override fun clear(mask: Int) = GLES20.glClear(mask)
    override fun enable(cap: Int) = GLES20.glEnable(cap)
    override fun disable(cap: Int) = GLES20.glDisable(cap)
    override fun depthFunc(func: Int) = GLES20.glDepthFunc(func)
    override fun depthMask(write: Boolean) = GLES20.glDepthMask(write)
    override fun blendFunc(src: Int, dst: Int) = GLES20.glBlendFunc(src, dst)
    override fun lineWidth(width: Float) = GLES20.glLineWidth(width)
    override fun lineWidthRange(): FloatArray {
        GLES20.glGetFloatv(GLES20.GL_ALIASED_LINE_WIDTH_RANGE, range, 0)
        return range.copyOf()
    }
    override fun error() = GLES20.glGetError()
}
