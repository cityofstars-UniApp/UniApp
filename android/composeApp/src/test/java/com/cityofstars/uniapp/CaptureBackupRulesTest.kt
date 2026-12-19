package com.cityofstars.uniapp

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureBackupRulesTest {
    @Test
    fun mergedManifestDisallowsBackupAndAllowsOnlyRequiredNetworkPermissions() {
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(
            PackageManager.GET_PERMISSIONS.toLong(),
        ))
        assertFalse(checkNotNull(info.applicationInfo).flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
        assertEquals(
            setOf(
                Manifest.permission.INTERNET,
                Manifest.permission.ACCESS_NETWORK_STATE,
                Manifest.permission.SYSTEM_ALERT_WINDOW,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.FOREGROUND_SERVICE,
                Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE,
                "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ),
            info.requestedPermissions.orEmpty().toSet(),
        )

        val config = Properties()
        val configStream = checkNotNull(javaClass.getResourceAsStream("/com/android/tools/test_config.properties"))
        configStream.use(config::load)
        val manifest = File(checkNotNull(config.getProperty("android_merged_manifest")))
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val application = factory.newDocumentBuilder().parse(manifest)
            .getElementsByTagName("application").item(0) as org.w3c.dom.Element
        val androidNamespace = "http://schemas.android.com/apk/res/android"
        assertEquals("@xml/backup_rules", application.getAttributeNS(androidNamespace, "fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", application.getAttributeNS(androidNamespace, "dataExtractionRules"))
    }

    @Test
    fun allBackupSectionsExcludeCredentialsScreenshotsAndDatabaseFiles() {
        val required = setOf(
            "sharedpref" to "github_credentials.xml",
            "file" to "screenshots/",
            "database" to "capture-records.db",
            "database" to "capture-records.db-wal",
            "database" to "capture-records.db-shm",
            "database" to "capture-records.db-journal",
        )
        val filesBySection = exclusionsBySection(R.xml.backup_rules) + exclusionsBySection(R.xml.data_extraction_rules)
        for (section in listOf("full-backup-content", "cloud-backup", "device-transfer")) {
            val missing = required - filesBySection[section].orEmpty()
            assertTrue("$section is missing exclusions: $missing", missing.isEmpty())
        }
    }

    private fun exclusionsBySection(xml: Int): Map<String, Set<Pair<String, String>>> {
        val sections = mutableMapOf<String, MutableSet<Pair<String, String>>>()
        RuntimeEnvironment.getApplication().resources.getXml(xml).use { parser ->
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG || parser.name !in BACKUP_SECTIONS) continue
                val paths = sections.getOrPut(parser.name) { mutableSetOf() }
                val sectionDepth = parser.depth
                while (parser.next() != XmlPullParser.END_DOCUMENT && parser.depth > sectionDepth) {
                    if (parser.eventType == XmlPullParser.START_TAG && parser.name == "exclude") {
                        paths += parser.getAttributeValue(null, "domain") to parser.getAttributeValue(null, "path")
                    }
                }
            }
        }
        return sections
    }

    private companion object {
        val BACKUP_SECTIONS = setOf("full-backup-content", "cloud-backup", "device-transfer")
    }
}
