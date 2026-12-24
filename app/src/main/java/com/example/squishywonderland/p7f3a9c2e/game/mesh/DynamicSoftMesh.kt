package com.example.squishywonderland.p7f3a9c2e.game.mesh

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshBufferWriter
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.math.Vector3

/**
 * 可动态更新的自定义网格封装（基于 PICO RawMesh）。
 *
 * 顶点数据排布（每顶点固定 36 字节）：
 * - 偏移 0：POSITION（3 个 Float，12 字节）—— 每帧更新的顶点位置
 * - 偏移 12：NORMAL（3 个 Float，12 字节）—— 每帧更新的平滑法线
 * - 偏移 24：COLOR（4 个无符号字节 UBYTE4，归一化）—— 蜡壳裂纹变黑、内馅大理石混色都靠它
 * - 偏移 28：UV0（2 个 Float，8 字节）—— 占位 UV（保留接口方便以后贴贴图）
 *
 * 注意：传进来的 ByteBuffer SDK 已经设置好 native 字节序，直接按【绝对字节偏移】写入即可，
 * 千万不要在回调结束后保存这个 buffer 引用。
 */
class DynamicSoftMesh(
    val vertexCount: Int,
    initialIndices: IntArray,
    name: String,
) {
    val positions = FloatArray(vertexCount * 3)
    val normals = FloatArray(vertexCount * 3)
    val colors = FloatArray(vertexCount * 3)
    private val uvs = FloatArray(vertexCount * 2)

    var indexCount: Int = initialIndices.size
        private set
    private val maxIndexCount = (initialIndices.size * 2).coerceAtLeast(4096)
    private val indexScratch = IntArray(maxIndexCount)

    val meshResource: MeshResource

    init {
        // 用简单平面参数当作 UV（捏捏乐主要靠顶点色与 PBR 粗糙度表现质感）
        for (i in 0 until vertexCount) {
            uvs[i * 2] = (i % 64) / 64f
            uvs[i * 2 + 1] = (i % 37) / 37f
            normals[i * 3 + 1] = 1f
        }
        meshResource = buildRawMesh(initialIndices, name)
    }

    private fun buildRawMesh(initialIndices: IntArray, name: String): MeshResource {
        val builder = RawMeshDescriptorBuilder()
        var desc: com.pico.spatial.core.ecs.resource.RawMeshDescriptor? = null
        var raw: RawMesh? = null
        try {
            builder.streamLayout(RawMeshStreamLayout(0, 0, 36))
            builder.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
            builder.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
            builder.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 24, 0))
            builder.streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 28, 0))
            builder.vertexCount(vertexCount)
            builder.indexCount(initialIndices.size)
            builder.indexType(MeshIndexSizeType.UNSIGNED_SHORT)
            builder.isDynamic(true)
            // 包围盒给得足够大（半宽 0.6m），防止碎片飞散或拉伸时被视锥剔除
            builder.boundingBox(BoundingBox(Vector3(0f, 0f, 0f), Vector3(0.6f, 0.6f, 0.6f)))
            builder.addSubMesh(0, initialIndices.size, 0, "main", PrimitiveType.TRIANGLES)
            desc = builder.build()

            raw = RawMesh.create(desc)
            raw.populateIndicesBuffer(RawMeshBufferWriter { buf ->
                val n = initialIndices.size
                var i = 0
                var byteOff = 0
                while (i < n) {
                    buf.putShort(byteOff, initialIndices[i].toShort())
                    byteOff += 2
                    i++
                }
                true
            })
            raw.populateVertexBuffer(0, RawMeshBufferWriter { buf -> writeVertices(buf); true })

            val mesh = MeshResource.createWithRawMesh(raw, name)
            return mesh
        } finally {
            try { raw?.close() } catch (_: Throwable) {}
            try { desc?.close() } catch (_: Throwable) {}
            try { builder.close() } catch (_: Throwable) {}
        }
    }

    /** 把当前 positions / normals / colors 推送到 GPU 顶点缓冲。 */
    fun uploadVertices() {
        meshResource.updateRawMeshVertexBuffer(0, RawMeshBufferWriter { buf ->
            writeVertices(buf)
            true
        })
    }

    private fun writeVertices(buf: java.nio.ByteBuffer) {
        val n = vertexCount
        var i = 0
        var byteOff = 0
        while (i < n) {
            val i3 = i * 3
            buf.putFloat(byteOff, positions[i3])
            buf.putFloat(byteOff + 4, positions[i3 + 1])
            buf.putFloat(byteOff + 8, positions[i3 + 2])
            buf.putFloat(byteOff + 12, normals[i3])
            buf.putFloat(byteOff + 16, normals[i3 + 1])
            buf.putFloat(byteOff + 20, normals[i3 + 2])
            // 线性颜色打包为 UBYTE4（alpha 恒为 255 不透明）
            val r = (colors[i3].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val g = (colors[i3 + 1].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val b = (colors[i3 + 2].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            buf.put(byteOff + 24, r.toByte())
            buf.put(byteOff + 25, g.toByte())
            buf.put(byteOff + 26, b.toByte())
            buf.put(byteOff + 27, 255.toByte())
            buf.putFloat(byteOff + 28, uvs[i * 2])
            buf.putFloat(byteOff + 32, uvs[i * 2 + 1])
            byteOff += 36
            i++
        }
    }

    /** 更新三角形索引（蜡壳碎裂有格子飞走后，把飞走的格子从原地面的壳索引里去掉）。 */
    fun uploadIndices(newIndices: IntArray, count: Int) {
        val safeCount = count.coerceAtMost(maxIndexCount)
        System.arraycopy(newIndices, 0, indexScratch, 0, safeCount)
        indexCount = safeCount
        meshResource.updateRawMeshIndicesBuffer(RawMeshBufferWriter { buf ->
            var i = 0
            var byteOff = 0
            while (i < safeCount) {
                buf.putShort(byteOff, indexScratch[i].toShort())
                byteOff += 2
                i++
            }
            true
        })
    }

    fun release() {
        try { meshResource.close() } catch (_: Throwable) {}
    }
}
