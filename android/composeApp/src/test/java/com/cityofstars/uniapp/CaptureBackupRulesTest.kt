package com.cityofstars.uniapp

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun appDisallowsBackupAndNetworkAndRulesExcludeScreenshots() {
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(
            PackageManager.GET_PERMISSIONS.toLong(),
        ))
        assertFalse(checkNotNull(info.applicationInfo).flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
        assertFalse(Manifest.permission.INTERNET in info.requestedPermissions.orEmpty())
        assertEquals(setOf("full-backup-content"), screenshotExclusions(R.xml.backup_rules))
        assertEquals(setOf("cloud-backup", "device-transfer"), screenshotExclusions(R.xml.data_extraction_rules))
    }

    private fun screenshotExclusions(xml: Int): Set<String> {
        val sections = mutableSetOf<String>()
        RuntimeEnvironment.getApplication().resources.getXml(xml).use { parser ->
            var parent = ""
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "full-backup-content", "cloud-backup", "device-transfer" -> parent = parser.name
                    "exclude" -> if (
                        parser.getAttributeValue(null, "domain") == "file" &&
                        parser.getAttributeValue(null, "path") == "screenshots/"
                    ) sections += parent
                }
            }
        }
        return sections
    }
}
