package com.realitylink.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.realitylink.data.AppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ReconstructionStepId {
    PickImage,
    RemoveBackground,
    GenerateMultiview,
    Generate3D,
    DownloadModel,
    OpenAR,
}

enum class StepStatus {
    NotStarted,
    Running,
    Success,
    Failed,
}

data class StepInfo(
    val id: ReconstructionStepId,
    val title: String,
    val tech: String,
    val status: StepStatus = StepStatus.NotStarted,
    val detail: String? = null,
)

data class ReconstructionStepperState(
    val steps: List<StepInfo>,
    val activeStep: ReconstructionStepId,
    val canProceed: Boolean = true,
    val taskId: String? = null,
    val localModelPath: String? = null,
)

class ReconstructionViewModel : ViewModel() {

    private val repo = AppContainer.repository

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ReconstructionStepperState> = _state.asStateFlow()

    fun selectImage() {
        // TODO: connect to image picker/CameraX; this only advances the flow.
        setStepStatus(ReconstructionStepId.PickImage, StepStatus.Success, "已选择（占位）")
        activate(ReconstructionStepId.RemoveBackground)
    }

    fun runRemoveBackground() {
        runStep(
            id = ReconstructionStepId.RemoveBackground,
            next = ReconstructionStepId.GenerateMultiview,
            actionName = "remove-background",
        )
    }

    fun runGenerateMultiview() {
        runStep(
            id = ReconstructionStepId.GenerateMultiview,
            next = ReconstructionStepId.Generate3D,
            actionName = "generate-multiview",
        )
    }

    fun runGenerate3D() {
        runStep(
            id = ReconstructionStepId.Generate3D,
            next = ReconstructionStepId.DownloadModel,
            actionName = "generate-3dgs",
        )
    }

    fun runDownloadModel() {
        viewModelScope.launch {
            setStepStatus(ReconstructionStepId.DownloadModel, StepStatus.Running, "下载中（占位）")
            // TODO: when server is available: download using taskId and save to app storage.
            delay(400)
            _state.value = _state.value.copy(localModelPath = "/sdcard/Download/realitylink/model.ply")
            setStepStatus(ReconstructionStepId.DownloadModel, StepStatus.Success, "已下载到本地（占位）")
            activate(ReconstructionStepId.OpenAR)
        }
    }

    fun markOpenARReady() {
        setStepStatus(ReconstructionStepId.OpenAR, StepStatus.Success, "可以进入 AR")
    }

    private fun runStep(
        id: ReconstructionStepId,
        next: ReconstructionStepId,
        actionName: String,
    ) {
        viewModelScope.launch {
            setStepStatus(id, StepStatus.Running, "执行中：$actionName")

            // NOTE: server may not be deployed. Keep this as a fast placeholder.
            // When server is ready, wire actual image bytes into multipart requests here.
            delay(350)

            // If needed later: call repo.* and set Failed on exception.
            val taskId = _state.value.taskId ?: "task_${System.currentTimeMillis()}"
            _state.value = _state.value.copy(taskId = taskId)
            setStepStatus(id, StepStatus.Success, "完成（taskId=$taskId）")
            activate(next)
        }
    }

    private fun activate(id: ReconstructionStepId) {
        _state.value = _state.value.copy(activeStep = id)
    }

    private fun setStepStatus(id: ReconstructionStepId, status: StepStatus, detail: String? = null) {
        val updated = _state.value.steps.map { s ->
            if (s.id == id) s.copy(status = status, detail = detail) else s
        }
        _state.value = _state.value.copy(steps = updated)
    }

    private fun initialState(): ReconstructionStepperState {
        val steps = listOf(
            StepInfo(ReconstructionStepId.PickImage, "1. 选择商品图片", "本地/URL"),
            StepInfo(ReconstructionStepId.RemoveBackground, "2. 去底", "BiRefNet"),
            StepInfo(ReconstructionStepId.GenerateMultiview, "3. 一生多", "Zero123++"),
            StepInfo(ReconstructionStepId.Generate3D, "4. 建模", "LGM"),
            StepInfo(ReconstructionStepId.DownloadModel, "5. 下载模型", "PLY / splat"),
            StepInfo(ReconstructionStepId.OpenAR, "6. 进入 AR", "ARCore + Vulkan/Native"),
        )
        return ReconstructionStepperState(
            steps = steps,
            activeStep = ReconstructionStepId.PickImage,
        )
    }
}
