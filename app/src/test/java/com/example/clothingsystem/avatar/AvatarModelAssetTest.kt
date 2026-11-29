package com.example.clothingsystem.avatar

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AvatarModelAssetTest {
    private val glb = File("src/main/assets/models/avatar.glb")

    private fun jsonChunk(): String {
        assertTrue(glb.exists(), "avatar.glb must be generated and committed")
        val bytes = glb.readBytes()
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val length = ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val type = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (type == 0x4E4F534A) return String(bytes, offset + 8, length, Charsets.UTF_8)
            offset += 8 + length
        }
        error("No JSON chunk in GLB")
    }

    @Test
    fun modelHasExpectedMorphTargets() {
        val json = jsonChunk()
        assertTrue(json.contains("height_max"), "height metric must map to a morph target")
        assertTrue(json.contains("weight_max"), "weight metric must map to a morph target")
        assertTrue(json.contains("cupsize_max"), "chest metric must map to a morph target")
        assertTrue(json.contains("age_max"), "age metric must map to a morph target")
        assertTrue(json.contains("chest_max"), "chest metric must map to a morph target")
        assertTrue(json.contains("waist_max"), "waist metric must map to a morph target")
        assertTrue(json.contains("hips_max"), "hips metric must map to a morph target")
        assertTrue(json.contains("shoulders_max"), "shoulders metric must map to a morph target")
        assertTrue(json.contains("neck_max"), "neck metric must map to a morph target")
    }

    @Test
    fun modelHasSkinTexture() {
        val json = jsonChunk()
        assertTrue(json.contains("\"images\""), "generated human must have a skin texture")
        assertTrue(json.contains("\"textures\""), "generated human must reference a texture")
    }

    @Test
    fun modelHasFaceAndGarmentNodes() {
        val json = jsonChunk()
        for (node in listOf("Face_Eyes", "Face_Hair", "Garment_Casual", "Garment_Elegant", "Garment_Shoes")) {
            assertTrue(json.contains(node), "GLB must contain $node")
        }
        for (morph in listOf("hide_Casual", "hide_Elegant", "hide_Shoes")) {
            assertTrue(json.contains(morph), "GLB must contain $morph")
        }
    }

    private fun targetCount(mesh: String): Int {
        val json = jsonChunk()
        val start = json.indexOf("\"name\":\"$mesh\",\"primitives\"")
        assertTrue(start >= 0, "GLB must contain mesh $mesh")
        val segment = json.substring(start, json.indexOf("}]}", start))
        val targets = segment.indexOf("\"targets\":[")
        return if (targets < 0) 0 else Regex("\\{\"POSITION\":").findAll(segment.substring(targets)).count()
    }

    @Test
    fun garmentsFollowTheBodyMorphs() {
        val bodyTargets = targetCount("base")
        assertTrue(bodyTargets > 0, "body must have morph targets")
        for (mesh in listOf("female_casualsuit01", "female_elegantsuit01", "shoes01")) {
            assertEquals(bodyTargets, targetCount(mesh), "$mesh must carry the body's morph targets to fit changed bodies")
        }
    }

    /** Largest absolute vertex offset, in metres, of the named morph target on the body mesh. */
    private fun maxMorphOffset(name: String): Float {
        val json = jsonChunk()
        val names = Regex("\"targetNames\":\\[([^]]*)]").find(json)!!.groupValues[1]
            .split(',').map { it.trim().trim('"') }
        val targetIndex = names.indexOf(name)
        assertTrue(targetIndex >= 0, "GLB must contain morph $name")
        val base = json.indexOf("\"name\":\"base\",\"primitives\"")
        val targets = json.substring(base, json.indexOf("}]}", base)).substringAfter("\"targets\":[")
        val accessor = Regex("\"POSITION\":(\\d+)").findAll(targets).map { it.groupValues[1].toInt() }
            .toList()[targetIndex]
        val accessors = json.substringAfter("\"accessors\":[").split("},{")
        val entry = accessors[accessor]
        fun bounds(key: String) = Regex("\"$key\":\\[([^]]*)]").find(entry)!!.groupValues[1]
            .split(',').map { it.trim().toFloat() }
        return (bounds("min") + bounds("max")).maxOf { kotlin.math.abs(it) }
    }

    private fun binChunkStart(): Int {
        val bytes = glb.readBytes()
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val length = ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val type = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (type == 0x004E4942) return offset + 8
            offset += 8 + length
        }
        error("No BIN chunk in GLB")
    }

    /** Per-vertex offsets (x, y, z interleaved) of a body morph target, read from the BIN chunk. */
    private fun morphDeltas(name: String): FloatArray {
        val json = jsonChunk()
        val names = Regex("\"targetNames\":\\[([^]]*)]").find(json)!!.groupValues[1]
            .split(',').map { it.trim().trim('"') }
        val base = json.indexOf("\"name\":\"base\",\"primitives\"")
        val targets = json.substring(base, json.indexOf("}]}", base)).substringAfter("\"targets\":[")
        val accessorIndex = Regex("\"POSITION\":(\\d+)").findAll(targets).map { it.groupValues[1].toInt() }
            .toList()[names.indexOf(name)]
        val accessor = json.substringAfter("\"accessors\":[").split("},{")[accessorIndex]
        val count = Regex("\"count\":(\\d+)").find(accessor)!!.groupValues[1].toInt()
        val view = Regex("\"bufferView\":(\\d+)").find(accessor)!!.groupValues[1].toInt()
        val viewEntry = json.substringAfter("\"bufferViews\":[").split("},{")[view]
        val viewOffset = Regex("\"byteOffset\":(\\d+)").find(viewEntry)?.groupValues?.get(1)?.toInt() ?: 0
        val buffer = ByteBuffer.wrap(glb.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val start = binChunkStart() + viewOffset
        return FloatArray(count * 3) { buffer.getFloat(start + it * 4) }
    }

    @Test
    fun oppositeMorphsDoNotShareABaselineOffset() {
        // weight_min and weight_max push in opposite directions, so per vertex they roughly
        // cancel. A shared offset means every slider move also shifts the body (about 3 cm).
        for (morph in listOf("weight", "muscle")) {
            val low = morphDeltas("${morph}_min")
            val high = morphDeltas("${morph}_max")
            val sums = (0 until low.size / 3).map { v ->
                val x = low[v * 3] + high[v * 3]
                val y = low[v * 3 + 1] + high[v * 3 + 1]
                val z = low[v * 3 + 2] + high[v * 3 + 2]
                kotlin.math.sqrt(x * x + y * y + z * z)
            }.sorted()
            val median = sums[sums.size / 2]
            assertTrue(median < 0.02f, "$morph min/max share a $median m common offset per vertex")
        }
    }

    @Test
    fun bodyMorphsMoveVerticesByPlausibleAmounts() {
        // Weight, muscle, cup size, firmness and gender reshape the body by a few centimetres.
        // Offsets of a metre mean the morph data is misaligned with the vertices (spiky skin).
        for (morph in listOf("weight_min", "weight_max", "muscle_max", "cupsize_max", "firmness_max", "gender_max")) {
            val offset = maxMorphOffset(morph)
            assertTrue(offset < 0.25f, "$morph moves a vertex by $offset m; the mesh would shred")
        }
    }

    @Test
    fun bodyMaterialIsOpaque() {
        val json = jsonChunk()
        val bodyMaterial = Regex("\"name\":\"Avatar\\.body\"[^}]*}").find(json)?.value ?: ""
        assertTrue(!bodyMaterial.contains("\"alphaMode\":\"BLEND\""), "body must not be see-through")
    }

    @Test
    fun allMorphsStartAtZero() {
        val json = jsonChunk()
        val weights = Regex("\"weights\":\\[([^]]*)]").find(json)?.groupValues?.get(1) ?: ""
        val nonzero = weights.split(',').map { it.trim().toFloatOrNull() ?: 0f }.count { it != 0f }
        assertEquals(0, nonzero, "morphs must start neutral; the app drives them from measurements")
    }
}
