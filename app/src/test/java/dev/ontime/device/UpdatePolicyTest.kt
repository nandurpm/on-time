package dev.ontime.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePolicyTest {
    private fun version(value: String) = UpdateVersion.parse(value)

    @Test fun majorUpgradeIsRequiredEvenWhenSignedPolicyDoesNotForce() {
        val policy = UpdatePolicy(version("7.0.0"), 7100000, version("0.1.0"), 1, false)
        assertTrue(policy.requiresUpdate(version("6.1.2"), 6101002))
    }

    @Test fun minorAndPatchUpgradesWithinTheSameMajorStayOptionalByDefault() {
        val installed = version("7.0.1")
        val minimum = version("7.0.0")
        assertFalse(UpdatePolicy(version("7.0.2"), 7100002, minimum, 1, false)
            .requiresUpdate(installed, 7100001))
        assertFalse(UpdatePolicy(version("7.1.0"), 7101000, minimum, 1, false)
            .requiresUpdate(installed, 7100001))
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
