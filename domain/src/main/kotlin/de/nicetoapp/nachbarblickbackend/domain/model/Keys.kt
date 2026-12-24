package de.nicetoapp.nachbarblickbackend.domain.model

// Official German area keys. Always text, a number would lose the leading 0

/** 2 digits, e.g. 08 = Baden-Württemberg */
@JvmInline
value class StateKey(val value: String) {
    init {
        requireDigits(value, 2)
    }
}

/** 5 digits, e.g. 08136 = Ostalbkreis */
@JvmInline
value class DistrictKey(val value: String) {
    init {
        requireDigits(value, 5)
    }

    val state get() = StateKey(value.take(2))
}

/** 8 digits, e.g. 08136088 = Aalen */
@JvmInline
value class MunicipalityKey(val value: String) {
    init {
        requireDigits(value, 8)
    }

    val district get() = DistrictKey(value.take(5))
}

private fun requireDigits(value: String, length: Int) =
    require(value.length == length && value.all { it in '0'..'9' }) { "Expected $length digits, got '$value'" }

/** A state (2 digits), district (5) or municipality (8), to work on only a part of Germany */
@JvmInline
value class AreaKey(val value: String) {
    init {
        require(value.length in setOf(2, 5, 8) && value.all { it in '0'..'9' }) {
            "$value is no area. Use the key of a state (08), a district (08136) or a municipality (08136065)"
        }
    }
}
