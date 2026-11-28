package com.tripperbridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PrivacyManifestTest {

    @Test
    fun offlineManifestDoesNotDeclareNetworkPermissions() {
        val projectDir = File(System.getProperty("tripper.projectDir") ?: "app")
        val mainManifest = File(projectDir, "src/main/AndroidManifest.xml")
        assertTrue("Expected main AndroidManifest.xml at ${mainManifest.absolutePath}", mainManifest.exists())

        val permissions = extractPermissions(mainManifest)
        if (!BuildConfig.OTA_ENABLED) {
            val activeInternet = permissions.filter { (name, nodeAttr) ->
                (name == "android.permission.INTERNET" || name == "android.permission.ACCESS_NETWORK_STATE") &&
                    nodeAttr != "remove"
            }
            assertTrue(
                "Offline build must not request active network permissions, found: $activeInternet",
                activeInternet.isEmpty()
            )
            assertFalse(
                "Offline build must not request REQUEST_INSTALL_PACKAGES",
                permissions.any { it.first == "android.permission.REQUEST_INSTALL_PACKAGES" }
            )
        } else {
            val otaManifest = File(projectDir, "src/githubOta/AndroidManifest.xml")
            if (otaManifest.exists()) {
                val otaPerms = extractPermissions(otaManifest).map { it.first }
                assertFalse(
                    "githubOta must not request REQUEST_INSTALL_PACKAGES",
                    otaPerms.contains("android.permission.REQUEST_INSTALL_PACKAGES")
                )
                assertFalse(
                    "githubOta must not request ACCESS_NETWORK_STATE",
                    otaPerms.contains("android.permission.ACCESS_NETWORK_STATE")
                )
            }
            val mergedOfflineManifest = File(
                projectDir,
                "build/intermediates/merged_manifests/offlineDebug/processOfflineDebugManifest/AndroidManifest.xml"
            )
            if (mergedOfflineManifest.exists()) {
                val mergedPerms = extractPermissions(mergedOfflineManifest).map { it.first }
                assertFalse(
                    "Merged offline manifest must never contain INTERNET",
                    mergedPerms.contains("android.permission.INTERNET")
                )
                assertFalse(
                    "Merged offline manifest must never contain ACCESS_NETWORK_STATE",
                    mergedPerms.contains("android.permission.ACCESS_NETWORK_STATE")
                )
            }
        }
    }

    private fun extractPermissions(manifestFile: File): List<Pair<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(manifestFile)

        val nodes = doc.getElementsByTagName("uses-permission")
        val result = mutableListOf<Pair<String, String>>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val name = el.getAttributeNS("http://schemas.android.com/apk/res/android", "name")
                .ifEmpty { el.getAttribute("android:name") }
            val toolsNode = el.getAttributeNS("http://schemas.android.com/tools", "node")
                .ifEmpty { el.getAttribute("tools:node") }
            result += name to toolsNode
        }
        return result
    }
}
