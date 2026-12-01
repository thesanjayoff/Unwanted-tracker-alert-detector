package org.nizhal.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val ALERT_DETAIL = "alert/{alertId}"
    const val SETTINGS = "settings"
    const val MANUAL_SWEEP = "sweep?target={target}&family={family}"
    const val SAFETY_GUIDE = "safety?family={family}"
    const val OWNER_AND_ZONES = "owner_zones"
    const val EVIDENCE = "evidence/{identityKey}"

    fun alertDetail(alertId: Long) = "alert/$alertId"
    fun manualSweep(target: String? = null, family: String? = null) =
        "sweep?target=${target ?: ""}&family=${family ?: ""}"
    fun safetyGuide(family: String? = null) = "safety?family=${family ?: ""}"
    fun evidence(identityKey: String) = "evidence/${identityKey}"
}

@Composable
fun NizhalNavHost(startDestination: String) {
    val navController: NavHostController = rememberNavController()

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = {
                navController.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
            })
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpenAlert = { id -> navController.navigate(Routes.alertDetail(id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenOwnerAndZones = { navController.navigate(Routes.OWNER_AND_ZONES) },
                onOpenSafetyGuide = { navController.navigate(Routes.safetyGuide()) },
            )
        }
        composable(Routes.ALERT_DETAIL) { backStackEntry ->
            val alertId = backStackEntry.arguments?.getString("alertId")?.toLongOrNull() ?: -1L
            AlertDetailScreen(
                alertId = alertId,
                onBack = { navController.popBackStack() },
                onStartSweep = { target, family -> navController.navigate(Routes.manualSweep(target, family)) },
                onOpenSafetyGuide = { family -> navController.navigate(Routes.safetyGuide(family)) },
                onOpenEvidence = { key -> navController.navigate(Routes.evidence(key)) },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.MANUAL_SWEEP) { backStackEntry ->
            val target = backStackEntry.arguments?.getString("target")?.takeIf { it.isNotBlank() }
            val family = backStackEntry.arguments?.getString("family")?.takeIf { it.isNotBlank() }
            ManualSweepScreen(targetIdentityKey = target, familyId = family, onBack = { navController.popBackStack() })
        }
        composable(Routes.SAFETY_GUIDE) { backStackEntry ->
            val family = backStackEntry.arguments?.getString("family")?.takeIf { it.isNotBlank() }
            SafetyGuideScreen(familyId = family, onBack = { navController.popBackStack() })
        }
        composable(Routes.OWNER_AND_ZONES) {
            OwnerAndZonesScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.EVIDENCE) { backStackEntry ->
            val key = backStackEntry.arguments?.getString("identityKey") ?: ""
            EvidenceScreen(identityKey = key, onBack = { navController.popBackStack() })
        }
    }
}
