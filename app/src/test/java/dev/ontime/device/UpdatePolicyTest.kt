package dev.ontime.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private fun version(value: String) = UpdateVersion.parse(value)

    @Test fun majorVersionsRequireAnUpdateAndMinorAndPatchVersionsAreOptional() {
        val examples = listOf(
            Triple("4.0.1", "4.0.2", false),
            Triple("4.0.1", "4.1.0", false),
            Triple("4.0.1", "5.0.0", true),
            Triple("5.2.0", "6.0.0", true),
            Triple("6.0.0", "6.0.1", false),
            Triple("6.0.1", "7.0.0", true),
            Triple("9.9.9", "10.0.0", true),
        )
        for ((installed, latest, mandatory) in examples) {
            val policy = UpdatePolicy(version(latest), 200, version("1.0.0"), 1, false)
            if (mandatory) assertTrue(policy.requiresUpdate(version(installed), 100))
            else assertFalse(policy.requiresUpdate(version(installed), 100))
        }
    }

    @Test fun explicitForceAndMinimumsCanRequireAnUpdateWithinTheSameMajor() {
        val installed = version("4.0.1")
        val next = version("4.1.0")
        assertTrue(UpdatePolicy(next, 200, version("1.0.0"), 1, true).requiresUpdate(installed, 100))
        assertTrue(UpdatePolicy(next, 200, version("4.0.2"), 1, false).requiresUpdate(installed, 100))
        assertTrue(UpdatePolicy(next, 200, version("1.0.0"), 150, false).requiresUpdate(installed, 100))
    }

    @Test fun higherVersionCodeAndSemanticVersionAreBothRequired() {
        val installed = version("4.0.1")
        assertFalse(UpdatePolicy(version("5.0.0"), 100, installed, 1, true).requiresUpdate(installed, 100))
        assertFalse(UpdatePolicy(version("4.0.0"), 200, version("1.0.0"), 1, true).requiresUpdate(installed, 100))
    }

    @Test(expected = IllegalArgumentException::class)
    fun previewVersionsAreRejected() {
        version("5.0.0-rc.1")
    }
}
