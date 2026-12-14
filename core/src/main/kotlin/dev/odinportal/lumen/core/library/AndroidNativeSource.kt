package dev.odinportal.lumen.core.library

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo

/**
 * Installed Android games, found through MAIN/LAUNCHER activities (package visibility comes from the
 * `<queries>` intents in the core manifest, never QUERY_ALL_PACKAGES).
 *
 * Artwork scheme: `android.resource://<package>/<resId>` pointing into the game's own resources. The
 * icon is the launcher activity's icon, the hero is the TV banner when the app declares one. Resource
 * ids change with app updates, which is why a package change triggers a refresh.
 */
class AndroidNativeSource(private val context: Context) : LibrarySource {
    override val source = GameSource.ANDROID_NATIVE
    override val providerPackage: String? = null

    override suspend fun discover(): List<DiscoveredGame> {
        val pm = context.packageManager
        val launchers = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
            PackageManager.ResolveInfoFlags.of(0),
        )
        val homeApps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.ResolveInfoFlags.of(0),
        ).map { it.activityInfo.packageName }.toSet()

        val apps = launchers
            .filter { isLibraryGame(it.activityInfo.applicationInfo, homeApps) }
            .groupBy { it.activityInfo.packageName }
            .map { (packageName, activities) -> preferredActivity(pm, packageName, activities).toDiscoveredGame(pm) }
        // games that are another app's shortcut pinned to Lumen ([PinnedShortcuts]), kept by every scan
        return apps + PinnedShortcuts.discover(context)
    }

    private fun isExcluded(packageName: String, homeApps: Set<String>): Boolean =
        packageName == context.packageName ||
            packageName.startsWith(Integrations.LUMEN_PACKAGE_PREFIX) ||
            packageName in homeApps ||
            packageName in Integrations.NOT_GAMES ||
            packageName in Emulation.emulatorPackages ||
            Integrations.isProviderPackage(packageName)

    /** Uses the same exclusions as discovery so provider apps remain available as tools. */
    fun isLibraryGame(info: ApplicationInfo, homeApps: Set<String>): Boolean =
        isGame(info) && !isExcluded(info.packageName, homeApps)

    /** [packageName] as a game whatever its category (the player adds it from Apps), or null when it has no launcher. */
    fun entryFor(packageName: String): DiscoveredGame? {
        val pm = context.packageManager
        val activities = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName),
            PackageManager.ResolveInfoFlags.of(0),
        )
        if (activities.isEmpty()) return null
        return preferredActivity(pm, packageName, activities).toDiscoveredGame(pm)
    }

    private fun preferredActivity(pm: PackageManager, packageName: String, activities: List<ResolveInfo>): ResolveInfo {
        val component = pm.getLaunchIntentForPackage(packageName)?.component
        return activities.firstOrNull { it.activityInfo.name == component?.className } ?: activities.first()
    }

    private fun ResolveInfo.toDiscoveredGame(pm: PackageManager): DiscoveredGame {
        val activity = activityInfo
        val packageName = activity.packageName
        val bannerRes = if (activity.banner != 0) activity.banner else activity.applicationInfo.banner
        return DiscoveredGame(
            id = GameIds.android(packageName),
            title = loadLabel(pm).toString().ifBlank { packageName },
            packageName = packageName,
            componentClass = activity.name,
            source = GameSource.ANDROID_NATIVE,
            artwork = GameArtwork(
                iconUri = resourceUri(packageName, iconResource.takeIf { it != 0 } ?: activity.iconResource),
                heroUri = resourceUri(packageName, bannerRes),
            ),
        )
    }

    companion object {
        @Suppress("DEPRECATION")
        fun isGame(info: ApplicationInfo): Boolean =
            info.category == ApplicationInfo.CATEGORY_GAME || (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0

        fun resourceUri(packageName: String, resId: Int): String? =
            if (resId == 0) null else "${ContentResolver.SCHEME_ANDROID_RESOURCE}://$packageName/$resId"
    }
}
