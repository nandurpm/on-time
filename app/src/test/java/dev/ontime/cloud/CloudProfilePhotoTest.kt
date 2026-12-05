package dev.ontime.cloud

import org.junit.Assert.*
import org.junit.Test

class CloudProfilePhotoTest {
    @Test fun pathUsesTheAccountFolderAndOneFixedFile() {
        val account = "12345678-1234-4abc-8def-123456789abc"
        assertEquals("profile-photos/$account/avatar.webp", cloudPhotoObjectPath(account))
    }

    @Test fun arbitraryPathsAndMalformedAccountIdsAreRejected() {
        for (value in listOf("", "../another-user", "%2f", "a/b", "https://host/photo",
            "12345678-1234-4abc-8def-123456789abc?x=true")) {
            assertNull(value, cloudPhotoObjectPath(value))
        }
    }

    @Test fun dimensionsAreBoundedBeforeBitmapDecode() {
        assertTrue(cloudPhotoBoundsAllowed(1254, 1254))
        assertTrue(cloudPhotoBoundsAllowed(2048, 2048))
        assertFalse(cloudPhotoBoundsAllowed(-1, 1254))
        assertFalse(cloudPhotoBoundsAllowed(2049, 1))
        assertFalse(cloudPhotoBoundsAllowed(1, 2049))
    }
}
