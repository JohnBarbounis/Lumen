package dev.odinportal.lumen.home

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidSystemActionsTest {
    @Suppress("DEPRECATION")
    @Test
    fun installedAppsUseLibraryGameClassification() {
        val context = RuntimeEnvironment.getApplication()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = shadowOf(context.packageManager)
        fun add(packageName: String, category: Int, flags: Int = 0) {
            val info = ApplicationInfo().apply {
                this.packageName = packageName
                this.category = category
                this.flags = flags
            }
            val resolve = ResolveInfo().apply {
                nonLocalizedLabel = packageName
                activityInfo = ActivityInfo().apply {
                    this.packageName = packageName
                    name = "$packageName.Main"
                    applicationInfo = info
                }
            }
            pm.addResolveInfoForIntent(launcher, resolve)
        }
        add("example.game", ApplicationInfo.CATEGORY_GAME)
        add("example.legacy", ApplicationInfo.CATEGORY_UNDEFINED, ApplicationInfo.FLAG_IS_GAME)
        add("com.limelight", ApplicationInfo.CATEGORY_GAME)
        add("example.tool", ApplicationInfo.CATEGORY_PRODUCTIVITY)

        val apps = AndroidSystemActions(context).installedApps().associateBy { it.packageName }
        assertTrue(apps.getValue("example.game").isGame)
        assertTrue(apps.getValue("example.legacy").isGame)
        assertFalse(apps.getValue("com.limelight").isGame)
        assertFalse(apps.getValue("example.tool").isGame)
    }
}
