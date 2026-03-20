package com.gesturetransfer.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.gesturetransfer.ui.screens.GalleryScreen
import com.gesturetransfer.ui.screens.MainScreen
import com.gesturetransfer.ui.screens.PermissionsScreen

sealed class Screen(val route: String) {
    object Permissions : Screen("permissions")
    object Main        : Screen("main")
    object Gallery     : Screen("gallery")
}

@Composable
fun AppNavHost(
    navController: NavHostController = rememberNavController()
) {
    NavHost(
        navController = navController,
        startDestination = Screen.Permissions.route
    ) {
        composable(Screen.Permissions.route) {
            PermissionsScreen(
                onAllGranted = {
                    navController.navigate(Screen.Main.route) {
                        popUpTo(Screen.Permissions.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Screen.Main.route) {
            MainScreen(
                onNavigateToGallery = { navController.navigate(Screen.Gallery.route) }
            )
        }

        composable(Screen.Gallery.route) {
            GalleryScreen(onBack = { navController.popBackStack() })
        }
    }
}
