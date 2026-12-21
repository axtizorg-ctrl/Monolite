package com.example.ui

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

const val NAV_DOCK_PINNED_COUNT = 4

data class NavDestinationSpec(
    val route: String,
    val labelRes: Int,
    val descriptionRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

val mainNavDestinations: List<NavDestinationSpec> = listOf(
    NavDestinationSpec(
        route = MonoliteRoutes.ROUTINES,
        labelRes = R.string.nav_routines,
        descriptionRes = R.string.nav_desc_routines,
        selectedIcon = Icons.Filled.GridView,
        unselectedIcon = Icons.Outlined.GridView,
        testTag = "nav_tab_routines"
    ),
    NavDestinationSpec(
        route = MonoliteRoutes.TASKS,
        labelRes = R.string.nav_tasks,
        descriptionRes = R.string.nav_desc_tasks,
        selectedIcon = Icons.Filled.CheckCircle,
        unselectedIcon = Icons.Outlined.CheckCircle,
        testTag = "nav_tab_tasks"
    ),
    NavDestinationSpec(
        route = MonoliteRoutes.HABITS,
        labelRes = R.string.nav_habits,
        descriptionRes = R.string.nav_desc_habits,
        selectedIcon = Icons.Filled.Loop,
        unselectedIcon = Icons.Outlined.Loop,
        testTag = "nav_tab_habits"
    ),
    NavDestinationSpec(
        route = MonoliteRoutes.FOCUS,
        labelRes = R.string.nav_focus,
        descriptionRes = R.string.nav_desc_focus,
        selectedIcon = Icons.Filled.Timer,
        unselectedIcon = Icons.Outlined.Timer,
        testTag = "nav_tab_focus"
    ),
    NavDestinationSpec(
        route = MonoliteRoutes.MONEY,
        labelRes = R.string.nav_money,
        descriptionRes = R.string.nav_desc_money,
        selectedIcon = Icons.Filled.AccountBalanceWallet,
        unselectedIcon = Icons.Outlined.AccountBalanceWallet,
        testTag = "nav_tab_money"
    ),
    NavDestinationSpec(
        route = MonoliteRoutes.BOTTLE,
        labelRes = R.string.nav_bottle,
        descriptionRes = R.string.nav_desc_bottle,
        selectedIcon = Icons.Filled.Science,
        unselectedIcon = Icons.Outlined.Science,
        testTag = "nav_tab_bottle"
    ),
    NavDestinationSpec(
        route = MonoliteRoutes.STREAK,
        labelRes = R.string.nav_streak,
        descriptionRes = R.string.nav_desc_streak,
        selectedIcon = Icons.AutoMirrored.Filled.ShowChart,
        unselectedIcon = Icons.AutoMirrored.Outlined.ShowChart,
        testTag = "nav_tab_streak"
    )
)

data class NavDockConfig(
    val pinnedRoutes: List<String> = DEFAULT_PINNED_ROUTES
) {
    val moreRoutes: List<String>
        get() = allValidRoutes.filterNot { it in pinnedRoutes }

    val pinnedDestinations: List<NavDestinationSpec>
        get() = pinnedRoutes.mapNotNull { route -> destinationsByRoute[route] }

    val moreDestinations: List<NavDestinationSpec>
        get() = moreRoutes.mapNotNull { route -> destinationsByRoute[route] }

    fun isRoutePinned(route: String): Boolean = route in pinnedRoutes

    fun swapPinnedWithMore(pinnedRoute: String, moreRoute: String): NavDockConfig {
        val normalized = normalize(pinnedRoutes)
        val index = normalized.indexOf(pinnedRoute)
        if (index == -1 || moreRoute !in allValidRoutes || moreRoute in normalized) {
            return NavDockConfig(normalized)
        }
        val updated = normalized.toMutableList()
        updated[index] = moreRoute
        return NavDockConfig(updated)
    }

    fun movePinned(route: String, direction: Int): NavDockConfig {
        val normalized = normalize(pinnedRoutes)
        val from = normalized.indexOf(route)
        if (from == -1) return NavDockConfig(normalized)
        val to = (from + direction).coerceIn(0, normalized.lastIndex)
        if (from == to) return NavDockConfig(normalized)
        val updated = normalized.toMutableList()
        val item = updated.removeAt(from)
        updated.add(to, item)
        return NavDockConfig(updated)
    }

    fun replaceSlot(slotIndex: Int, newRoute: String): NavDockConfig {
        val normalized = normalize(pinnedRoutes)
        if (slotIndex !in 0 until NAV_DOCK_PINNED_COUNT || newRoute !in allValidRoutes) {
            return NavDockConfig(normalized)
        }
        val existingIndex = normalized.indexOf(newRoute)
        if (existingIndex == slotIndex) return NavDockConfig(normalized)
        val updated = normalized.toMutableList()
        if (existingIndex != -1) {
            // Swap positions if the target tab is already pinned in another slot
            val previous = updated[slotIndex]
            updated[slotIndex] = newRoute
            updated[existingIndex] = previous
        } else {
            updated[slotIndex] = newRoute
        }
        return NavDockConfig(updated)
    }

    companion object {
        val DEFAULT_PINNED_ROUTES: List<String> = listOf(
            MonoliteRoutes.ROUTINES,
            MonoliteRoutes.TASKS,
            MonoliteRoutes.HABITS,
            MonoliteRoutes.FOCUS
        )

        private val allValidRoutes: List<String> = mainNavDestinations.map { it.route }
        private val destinationsByRoute: Map<String, NavDestinationSpec> =
            mainNavDestinations.associateBy { it.route }

        fun normalize(rawRoutes: List<String>): List<String> {
            val result = mutableListOf<String>()
            for (route in rawRoutes) {
                val clean = route.trim()
                if (clean in allValidRoutes && clean !in result) {
                    result.add(clean)
                }
                if (result.size == NAV_DOCK_PINNED_COUNT) break
            }
            for (fallback in DEFAULT_PINNED_ROUTES) {
                if (result.size == NAV_DOCK_PINNED_COUNT) break
                if (fallback !in result) result.add(fallback)
            }
            for (fallback in allValidRoutes) {
                if (result.size == NAV_DOCK_PINNED_COUNT) break
                if (fallback !in result) result.add(fallback)
            }
            return result
        }

        fun resetToDefault(): NavDockConfig = NavDockConfig(DEFAULT_PINNED_ROUTES)
    }
}

class NavDockPreferences(
    context: Context,
    prefsName: String = "monolite_prefs"
) {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    fun load(): NavDockConfig {
        val raw = prefs.getString(KEY_PINNED_ROUTES, null) ?: return NavDockConfig.resetToDefault()
        val parsed = raw.split(",").filter { it.isNotBlank() }
        return NavDockConfig(NavDockConfig.normalize(parsed))
    }

    fun save(config: NavDockConfig) {
        val normalized = NavDockConfig.normalize(config.pinnedRoutes)
        prefs.edit()
            .putString(KEY_PINNED_ROUTES, normalized.joinToString(","))
            .apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_PINNED_ROUTES).apply()
    }

    companion object {
        internal const val KEY_PINNED_ROUTES = "nav_dock_pinned_routes"
    }
}
