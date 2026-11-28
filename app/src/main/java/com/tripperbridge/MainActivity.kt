package com.tripperbridge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import com.tripperbridge.permissions.PermissionHelper
import com.tripperbridge.ui.TripperMainViewModel
import com.tripperbridge.ui.navigation.TripperAppScaffold
import com.tripperbridge.ui.theme.TripperBridgeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: TripperMainViewModel by viewModels()

    private val runtimePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val widthSizeClass = calculateWindowSizeClass(this).widthSizeClass
            TripperBridgeTheme {
                TripperAppScaffold(
                    viewModel = viewModel,
                    widthSizeClass = widthSizeClass,
                    onRequestRuntimePermissions = {
                        runtimePermissionLauncher.launch(PermissionHelper.requiredRuntimePermissions)
                    },
                    onOpenNotificationListenerSettings = {
                        startActivity(PermissionHelper.notificationListenerSettingsIntent())
                    },
                    onOpenBatterySettings = {
                        startActivity(PermissionHelper.batteryOptimizationSettingsIntent())
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }
}
