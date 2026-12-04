package dev.ontime.device

internal data class UpdateVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<UpdateVersion> {
    override fun compareTo(other: UpdateVersion): Int =
        compareValuesBy(this, other, UpdateVersion::major, UpdateVersion::minor, UpdateVersion::patch)

    companion object {
        private val pattern = Regex("v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)")
        fun parse(value: String): UpdateVersion {
            val parts = requireNotNull(pattern.matchEntire(value)) { "Invalid release version" }.groupValues
            return UpdateVersion(parts[1].toInt(), parts[2].toInt(), parts[3].toInt())
        }
    }
}

internal data class UpdatePolicy(
    val version: UpdateVersion,
    val code: Long,
    val minimum: UpdateVersion,
    val minimumCode: Long,
    val force: Boolean,
) {
    init {
        require(code in 1..2_100_000_000 && minimumCode in 1..code && minimum <= version)
    }

    fun requiresUpdate(installed: UpdateVersion, installedCode: Long): Boolean =
        version > installed && code > installedCode &&
            (force || version.major > installed.major || installed < minimum || installedCode < minimumCode)
}
