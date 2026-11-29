package com.example.clothingsystem.avatar

data class MorphControl(
    val key: String,
    val label: String,
    val paired: Boolean,
)

object MorphMapping {
    private val labels = mapOf(
        "gender" to "Gender",
        "age" to "Age",
        "muscle" to "Muscle",
        "weight" to "Weight",
        "proportions" to "Proportions",
        "height" to "Height",
        "cupsize" to "Cup size",
        "firmness" to "Firmness",
        "chest" to "Chest",
        "waist" to "Waist",
        "hips" to "Hips",
        "shoulders" to "Shoulders",
        "neck" to "Neck",
        "thighs" to "Thighs",
    )

    fun controls(names: List<String>): List<MorphControl> {
        val pairedBases = names.filter { it.endsWith("_min") }.map { it.removeSuffix("_min") }.toSet()
        return names.mapNotNull { name ->
            when {
                name.endsWith("_min") && pairedBases.contains(name.removeSuffix("_min")) -> {
                    val base = name.removeSuffix("_min")
                    MorphControl(base, pretty(base), true)
                }
                name.endsWith("_max") && pairedBases.contains(name.removeSuffix("_max")) -> null
                else -> MorphControl(name, pretty(name), false)
            }
        }
    }

    fun weights(control: MorphControl, value: Float): Map<String, Float> {
        if (!control.paired) return mapOf(control.key to value)
        val min = ((0.5f - value) * 2f).coerceIn(0f, 1f)
        val max = ((value - 0.5f) * 2f).coerceIn(0f, 1f)
        return mapOf("${control.key}_min" to min, "${control.key}_max" to max)
    }

    fun value(control: MorphControl, weights: Map<String, Float>, defaults: Map<String, Float>): Float {
        if (!control.paired) return weights[control.key] ?: defaults[control.key] ?: 0f
        val min = weights["${control.key}_min"] ?: defaults["${control.key}_min"] ?: 0f
        val max = weights["${control.key}_max"] ?: defaults["${control.key}_max"] ?: 0f
        return (0.5f + (max - min) / 2f).coerceIn(0f, 1f)
    }

    private fun pretty(name: String): String = labels[name] ?: name
        .replace("\$md-", "detail ")
        .replace("\$as", "Asian")
        .replace("\$ca", "Caucasian")
        .replace("\$af", "African")
        .replace("\$fe", "female")
        .replace("\$ma", "male")
        .replace("\$yn", "young")
        .replace("\$av", "average")
        .replace("\$mu", "muscle")
        .replace("\$wg", "weight")
        .replace("\$", "")
        .replace('-', ' ')
        .trim()
        .replaceFirstChar { it.uppercase() }
}

data class Measurements(
    val heightCm: Float = 170f,
    val weightKg: Float = 70f,
    val chestCm: Float = 95f,
    val waistCm: Float = 85f,
    val hipsCm: Float = 98f,
    val shoulderCm: Float = 44f,
    val neckCm: Float = 37f,
    val ageYears: Float = 30f,
    val muscleTone: Float = 5f,
    val firmness: Float = 5f,
) {
    fun toControlValues(): Map<String, Float> {
        // MorphMapping.weights() treats 0.5 as neutral, so every metric must be centred on
        // its reference value. Previously raw 0..1 values were passed straight through, which
        // pushed even the default body hard toward the "_min" morphs.
        fun control(value: Float, min: Float, max: Float, reference: Float, range: Float): Float {
            val normalized = ((value - min) / (max - min)).coerceIn(0f, 1f)
            val referenceNormalized = (reference - min) / (max - min)
            return (0.5f + (normalized - referenceNormalized) * range).coerceIn(0f, 1f)
        }
        fun norm(value: Float, min: Float, max: Float) = ((value - min) / (max - min)).coerceIn(0f, 1f)
        fun blend(a: Float, b: Float) = a * 0.75f + b * 0.25f

        val mass = control(weightKg, 40f, 150f, 70f, 0.6f)
        return mapOf(
            "height" to control(heightCm, 140f, 210f, 170f, 0.35f),
            "chest" to control(chestCm, 70f, 130f, 95f, 0.6f),
            "waist" to control(waistCm, 55f, 140f, 85f, 0.6f),
            "hips" to control(hipsCm, 75f, 150f, 98f, 0.6f),
            "shoulders" to control(shoulderCm, 35f, 55f, 44f, 0.6f),
            "neck" to control(neckCm, 28f, 50f, 37f, 0.6f),
            "thighs" to blend(mass, control(hipsCm, 75f, 150f, 98f, 0.3f)),
            "weight" to mass,
            "muscle" to control(muscleTone, 0f, 10f, 5f, 0.5f),
            "age" to control(ageYears, 5f, 90f, 30f, 0.5f),
            "firmness" to control(firmness, 0f, 10f, 5f, 0.4f),
        )
    }

    fun serialise(): String = FIELDS.joinToString(",") { it.get(this).toString() }

    companion object {
        /** Returns defaults for anything that is not exactly one number per field. */
        fun deserialise(value: String): Measurements {
            val numbers = value.split(',').map { it.trim().toFloatOrNull() }
            if (numbers.size != FIELDS.size || numbers.any { it == null }) return Measurements()
            return fromFieldValues(numbers.map { it!! })
        }

        /** Builds measurements from values in [FIELDS] order, so UI code never relies on positions. */
        fun fromFieldValues(values: List<Float>): Measurements {
            require(values.size == FIELDS.size) { "expected ${FIELDS.size} values, got ${values.size}" }
            fun of(label: String) = values[FIELDS.indexOfFirst { it.label == label }]
            return Measurements(
                heightCm = of("Height"), weightKg = of("Weight"), chestCm = of("Chest"),
                waistCm = of("Waist"), hipsCm = of("Hips"), shoulderCm = of("Shoulders"),
                neckCm = of("Neck"), ageYears = of("Age"), muscleTone = of("Muscle tone"),
                firmness = of("Firmness"),
            )
        }

        val FIELDS = listOf(
            Field("Height", "cm", 140f, 210f) { it.heightCm },
            Field("Weight", "kg", 40f, 150f) { it.weightKg },
            Field("Chest", "cm", 70f, 130f) { it.chestCm },
            Field("Waist", "cm", 55f, 140f) { it.waistCm },
            Field("Hips", "cm", 75f, 150f) { it.hipsCm },
            Field("Shoulders", "cm", 35f, 55f) { it.shoulderCm },
            Field("Neck", "cm", 28f, 50f) { it.neckCm },
            Field("Age", "years", 5f, 90f) { it.ageYears },
            Field("Muscle tone", "0-10", 0f, 10f) { it.muscleTone },
            Field("Firmness", "0-10", 0f, 10f) { it.firmness },
        )
    }

    data class Field(
        val label: String,
        val unit: String,
        val min: Float,
        val max: Float,
        val get: (Measurements) -> Float,
    )
}
