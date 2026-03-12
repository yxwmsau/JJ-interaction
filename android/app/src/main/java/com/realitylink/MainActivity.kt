package com.realitylink

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState
import com.realitylink.ui.FlowScreen
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.ar.ARPreviewScreen
import com.realitylink.ui.checkout.CheckoutScreen
import com.realitylink.ui.home.HomeScreen
import com.realitylink.ui.legacy.LegacyTestScreen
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

                BackHandler(enabled = state.currentScreen != FlowScreen.Home) {
                    viewModel.goBack()
                }

                when (state.currentScreen) {
                    FlowScreen.Home -> HomeScreen(state = state, viewModel = viewModel)
                    FlowScreen.Products -> ProductListScreen(state = state, viewModel = viewModel)
                    FlowScreen.Reconstruction -> ReconstructionScreen(state = state, viewModel = viewModel)
                    FlowScreen.ARPreview -> ARPreviewScreen(state = state, viewModel = viewModel)
                    FlowScreen.Checkout -> CheckoutScreen(state = state, viewModel = viewModel)
                    FlowScreen.Legacy -> LegacyTestScreen(onBack = { viewModel.goBack() })
                }
            }
        }
    }
}
