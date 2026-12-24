package com.mtga.app.navigation

import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Point 90 read from the merged manifest the build makes, not from the source file: the application carries
 * android:intentMatchingFlags="enforceIntentFilter". Robolectric does not expose that attribute (ApplicationInfo has no
 * field for it), so the test reads the merged manifest file the build makes for the unit tests (mergeDebugUnitTestManifest),
 * the one AGP's unit test config hands Robolectric. LinkedOut's test as it is:
 * https://raw.githubusercontent.com/213YaZ786/LinkedOut/main/app/src/test/java/com/linkedout/app/navigation/MergedManifestTest.kt#MergedManifestTest
 */
class MergedManifestTest {

    @Test
    fun mergedApplication_enforcesIntentFilter() {
        val path = "build/intermediates/merged_manifest/debugUnitTest/mergeDebugUnitTestManifest/AndroidManifest.xml"
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(java.io.File(path))
        val application = document.getElementsByTagName("application").item(0) as org.w3c.dom.Element
        assertEquals(
            "enforceIntentFilter",
            application.getAttributeNS("http://schemas.android.com/apk/res/android", "intentMatchingFlags")
        )
    }
}
