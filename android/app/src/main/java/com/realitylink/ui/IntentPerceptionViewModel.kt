package com.realitylink.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.realitylink.data.AppContainer
import com.realitylink.network.EnvironmentAnalysisResponse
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

class IntentPerceptionViewModel : ViewModel() {

    private val repo = AppContainer.repository

    private val _state = MutableStateFlow<IntentUiState>(IntentUiState.Idle)
    val state: StateFlow<IntentUiState> = _state.asStateFlow()

    fun analyze(image: MultipartBody.Part, voiceCommand: RequestBody) {
        viewModelScope.launch {
            _state.value = IntentUiState.Loading
            val result = repo.analyzeEnvironment(image, voiceCommand)
            _state.value = result.fold(
                onSuccess = { IntentUiState.Success(it) },
                onFailure = { IntentUiState.Error(it.message ?: "unknown error") },
            )
        }
    }
}
