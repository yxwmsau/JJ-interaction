package com.realitylink.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.realitylink.data.AppContainer
import com.realitylink.network.EnvironmentAnalysisResponse
import com.realitylink.network.ProductItem
import com.realitylink.network.ProductSearchRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MultipartBody
import okhttp3.RequestBody

sealed interface IntentUiState {
    data object Idle : IntentUiState
    data object Loading : IntentUiState
    data class Success(val data: EnvironmentAnalysisResponse) : IntentUiState
    data class Error(val message: String) : IntentUiState
}

sealed interface ProductSearchUiState {
    data object Idle : ProductSearchUiState
    data object Loading : ProductSearchUiState
    data class Success(val products: List<ProductItem>) : ProductSearchUiState
    data class Error(val message: String) : ProductSearchUiState
}

class IntentPerceptionViewModel : ViewModel() {

    private val repo = AppContainer.repository

    private val _state = MutableStateFlow<IntentUiState>(IntentUiState.Idle)
    val state: StateFlow<IntentUiState> = _state.asStateFlow()

    private val _searchState = MutableStateFlow<ProductSearchUiState>(ProductSearchUiState.Idle)
    val searchState: StateFlow<ProductSearchUiState> = _searchState.asStateFlow()

    fun analyze(token: String?, image: MultipartBody.Part?, voiceCommand: RequestBody) {
        viewModelScope.launch {
            _state.value = IntentUiState.Loading
            val result = repo.analyzeEnvironment(token, image, voiceCommand)
            _state.value = result.fold(
                onSuccess = { IntentUiState.Success(it) },
                onFailure = { IntentUiState.Error(it.message ?: "unknown error") },
            )
        }
    }

    fun searchProductsByText(token: String?, text: String) {
        val query = text.trim()
        if (query.isBlank()) {
            _searchState.value = ProductSearchUiState.Error("请输入检索关键词")
            return
        }
        viewModelScope.launch {
            _searchState.value = ProductSearchUiState.Loading
            val request = ProductSearchRequest(
                category = query,
                maxResults = 5,
            )
            val result = repo.searchProducts(token, request)
            _searchState.value = result.fold(
                onSuccess = { ProductSearchUiState.Success(it.products) },
                onFailure = { ProductSearchUiState.Error(it.message ?: "unknown error") },
            )
        }
    }
}
