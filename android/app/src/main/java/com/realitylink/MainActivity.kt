package com.realitylink

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState
import com.realitylink.ui.FlowScreen
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.ar.ARPreviewScreen
import com.realitylink.ui.auth.LoginScreen
import com.realitylink.ui.checkout.CheckoutScreen
import com.realitylink.ui.history.HistoryDetailScreen
import com.realitylink.ui.history.HistoryScreen
import com.realitylink.ui.help.HelpCenterScreen
import com.realitylink.ui.home.HomeScreen
import com.realitylink.ui.legacy.LegacyTestScreen
import com.realitylink.ui.profile.ProfileScreen
import com.realitylink.ui.products.ProductListScreen
import com.realitylink.ui.reconstruction.ReconstructionScreen
import com.realitylink.ui.theme.RealityLinkTheme
import com.realitylink.util.checkAndRequestPermissions

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        checkAndRequestPermissions(this) {
            // Permission is available. Camera/mic dependent screens can work directly.
        }

        setContent {
            RealityLinkTheme {
                val viewModel: SharedFlowViewModel = viewModel()
                val state by viewModel.state.collectAsState()

                LaunchedEffect(Unit) {
                    viewModel.initializeSession(this@MainActivity)
                }

                BackHandler(enabled = state.currentScreen != FlowScreen.Home && state.currentScreen != FlowScreen.Login) {
                    viewModel.goBack()
                }

                when (state.currentScreen) {
                    FlowScreen.Login -> LoginScreen(state = state, viewModel = viewModel)
                    FlowScreen.Home -> HomeScreen(state = state, viewModel = viewModel)
                    FlowScreen.Products -> ProductListScreen(state = state, viewModel = viewModel)
                    FlowScreen.Reconstruction -> ReconstructionScreen(state = state, viewModel = viewModel)
                    FlowScreen.ARPreview -> ARPreviewScreen(state = state, viewModel = viewModel)
                    FlowScreen.Checkout -> CheckoutScreen(state = state, viewModel = viewModel)
                    FlowScreen.Profile -> ProfileScreen(state = state, viewModel = viewModel)
                    FlowScreen.History -> HistoryScreen(state = state, viewModel = viewModel)
                    FlowScreen.HistoryDetail -> HistoryDetailScreen(state = state, viewModel = viewModel)
                    FlowScreen.Help -> HelpCenterScreen(state = state, viewModel = viewModel)
                    FlowScreen.Legacy -> LegacyTestScreen(onBack = { viewModel.goBack() })
                }
            }
        }
    }
}
