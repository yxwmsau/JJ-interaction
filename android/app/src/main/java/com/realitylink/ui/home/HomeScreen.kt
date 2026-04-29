package com.realitylink.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.realitylink.ui.FlowScreen
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.FeedbackPanel
import com.realitylink.ui.components.FeedbackTone
import com.realitylink.ui.components.LoadingOverlay
import com.realitylink.ui.components.VoiceInputButton
import java.io.File
import java.util.concurrent.Executors

@Composable
fun HomeScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var voiceText by remember { mutableStateOf(state.voiceCommand) }
    var showTextInput by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }
    var voiceHint by remember { mutableStateOf<String?>(null) }

    val imageCapture = remember { ImageCapture.Builder().build() }

    // MediaRecorder-based recording → server-side ASR via DashScope qwen-audio
    var audioFile by remember { mutableStateOf<File?>(null) }
    val mediaRecorder = remember { mutableStateOf<MediaRecorder?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            mediaRecorder.value?.let { r ->
                try { r.stop() } catch (_: Exception) {}
                r.release()
            }
        }
    }

    fun startRecording() {
        val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        audioFile = file
        @Suppress("DEPRECATION")
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            MediaRecorder(context) else MediaRecorder()
        try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setOutputFile(file.absolutePath)
            recorder.prepare()
            recorder.start()
            mediaRecorder.value = recorder
            isListening = true
            voiceHint = null
        } catch (_: Exception) {
            recorder.release()
            mediaRecorder.value = null
            isListening = false
            voiceHint = "无法启动录音，请检查麦克风权限或确认当前没有其他应用占用。"
        }
    }

    fun stopRecordingAndTranscribe() {
        val recorder = mediaRecorder.value ?: return
        try { recorder.stop() } catch (_: Exception) {}
        recorder.release()
        mediaRecorder.value = null
        isListening = false
        val file = audioFile ?: return
        audioFile = null
        viewModel.transcribeAudio(file)
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted) {
                voiceHint = null
                startRecording()
            } else {
                voiceHint = "未授予麦克风权限，你仍可改用文字输入后继续分析。"
                showTextInput = true
            }
        },
    )

    fun toggleSpeech() {
        if (isListening) {
            stopRecordingAndTranscribe()
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startRecording()
            } else {
                audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // Sync local voiceText when server transcription completes
    LaunchedEffect(state.voiceCommand) {
        if (!isListening && state.voiceCommand != voiceText) {
            voiceText = state.voiceCommand
            voiceHint = null
        }
    }

    val captureEnabled = !state.analyzeLoading && !isListening && !state.isTranscribing
    val inputModeLabel = if (showTextInput) "当前方式：文字补充" else "当前方式：语音优先"
    val statusMessage = when {
        isListening -> "正在收音，点击中间按钮结束录音后会自动转写。"
        state.isTranscribing -> "语音正在转成文字，完成后可直接开始分析。"
        voiceText.isNotBlank() -> "需求已记录，右侧按钮会拍照并进入商品推荐。"
        else -> "还没有输入需求；直接分析也可以，系统会先按默认场景给出推荐。"
    }

    fun captureAndAnalyze() {
        val file = File(context.cacheDir, "scene_${System.currentTimeMillis()}.jpg")
        val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()

        imageCapture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val bytes = file.readBytes()
                    file.delete()
                    viewModel.analyzeScene(bytes, voiceText)
                }

                override fun onError(exc: ImageCaptureException) {
                    // Fallback: analyze without image
                    viewModel.analyzeScene(null, voiceText)
                }
            },
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Camera Preview as background
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture,
                        )
                    } catch (_: Exception) {
                        // Camera not available (emulator)
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Top gradient overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent),
                    ),
                ),
        )

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "RealityLink",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.weight(1f))
            IconButton(onClick = { viewModel.goToHelp() }) {
                Icon(
                    Icons.Default.HelpOutline,
                    contentDescription = "帮助中心",
                    tint = Color.White,
                )
            }
            IconButton(onClick = { viewModel.goToHistory() }) {
                Icon(
                    Icons.Default.History,
                    contentDescription = "历史记录",
                    tint = Color.White,
                )
            }
            IconButton(onClick = { viewModel.goToProfile() }) {
                Icon(
                    Icons.Default.Person,
                    contentDescription = "个人中心",
                    tint = Color.White,
                )
            }
            // Settings / legacy entry
            IconButton(
                onClick = { viewModel.navigateTo(FlowScreen.Legacy) },
            ) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "测试工具",
                    tint = Color.White,
                )
            }
            IconButton(onClick = { viewModel.logout(context) }) {
                Icon(
                    Icons.Default.Logout,
                    contentDescription = "退出登录",
                    tint = Color.White,
                )
            }
        }

        // Bottom panel overlay
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)),
                    ),
                )
                .padding(bottom = 32.dp, start = 20.dp, end = 20.dp, top = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Instruction hint
            Text(
                text = "对准你想改造的空间，说出你的需求",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.14f),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "三步完成推荐",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "1. 对准目标区域  2. 说出风格/预算  3. 点击右侧按钮拍照并分析",
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                    Text(
                        text = "提示：如果现场不方便说话，可切换到文字输入；如果不输入需求，系统也会先给出默认推荐。",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.12f),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = inputModeLabel,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = voiceHint ?: statusMessage,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val reconstructionRunning = state.reconstructionStage in setOf(
                "uploading",
                "removing_bg",
                "multiview",
                "generating",
                "downloading",
            )
            val reconstructionReady = state.reconstructionStage == "done" && state.selectedProduct != null
            val agentNeedsAttention = state.agentStatus in setOf(
                "running",
                "waiting_confirmation",
                "failed",
                "completed",
            )

            AnimatedVisibility(visible = reconstructionRunning || reconstructionReady || agentNeedsAttention) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when {
                        agentNeedsAttention -> {
                            HomeTaskCard(
                                title = when (state.agentStatus) {
                                    "running" -> "同款检索正在后台执行"
                                    "waiting_confirmation" -> "同款检索等待你的确认"
                                    "failed" -> "同款检索上次未完成"
                                    "completed" -> "同款检索已完成"
                                    else -> "你有一个待处理任务"
                                },
                                summary = when (state.agentStatus) {
                                    "running" -> "你可以先返回首页继续浏览，稍后再回到下单页查看进度。"
                                    "waiting_confirmation" -> "系统已经停在确认点，只有你确认后才会继续自动化操作。"
                                    "failed" -> "自动代理失败不会丢失当前商品，你仍可继续使用手动平台入口。"
                                    "completed" -> "自动同款检索已经完成，你可以回到下单页继续处理结果。"
                                    else -> ""
                                },
                                primaryLabel = "前往下单页",
                                onPrimary = { viewModel.navigateTo(FlowScreen.Checkout) },
                                secondaryLabel = "查看帮助",
                                onSecondary = { viewModel.goToHelp() },
                            )
                        }

                        reconstructionRunning -> {
                            HomeTaskCard(
                                title = "3D 建模正在后台进行",
                                summary = "当前阶段：${stageMessageForHome(state.reconstructionStage)}。你可以先查看历史或帮助中心，稍后再回来。",
                                primaryLabel = "继续查看",
                                onPrimary = { viewModel.navigateTo(FlowScreen.Reconstruction) },
                                secondaryLabel = "查看帮助",
                                onSecondary = { viewModel.goToHelp() },
                            )
                        }

                        reconstructionReady -> {
                            HomeTaskCard(
                                title = "3D 模型已经准备好",
                                summary = if (state.reconstructionCacheHit) {
                                    "这次命中了 Phase3 缓存，建议直接进入 AR 预览确认摆放效果。"
                                } else {
                                    "新的 3D 模型已生成完成，可以直接进入 AR 预览。"
                                },
                                primaryLabel = "进入 AR 预览",
                                onPrimary = { viewModel.goToARPreview() },
                                secondaryLabel = "查看帮助",
                                onSecondary = { viewModel.goToHelp() },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                }
            }

            // Voice command display / text input
            AnimatedVisibility(visible = voiceText.isNotBlank() || showTextInput) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.15f),
                    ) {
                        OutlinedTextField(
                            value = voiceText,
                            onValueChange = {
                                voiceText = it
                                viewModel.updateVoiceCommand(it)
                            },
                            placeholder = {
                                Text(
                                    "描述你的需求，例如：这个空间想更柔和，适合小户型",
                                    color = Color.White.copy(alpha = 0.5f),
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                cursorColor = Color.White,
                            ),
                            singleLine = true,
                        )
                    }

                    if (isListening || state.isTranscribing || voiceText.isNotBlank()) {
                        Text(
                            text = if (isListening) "录音中... 再次点击停止录音"
                            else if (state.isTranscribing) "正在转录，请稍候..."
                            else "当前需求：$voiceText",
                            color = Color.White.copy(alpha = 0.82f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Keyboard toggle
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { showTextInput = !showTextInput },
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.White.copy(alpha = 0.15f), CircleShape),
                    ) {
                        Icon(
                            imageVector = if (showTextInput) Icons.Default.Mic else Icons.Default.Edit,
                            contentDescription = "切换输入方式",
                            tint = Color.White,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (showTextInput) "收起文本" else "文字输入",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                    )
                }

                // Voice button (center, large)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    VoiceInputButton(
                        isListening = isListening,
                        onClick = { toggleSpeech() },
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isListening) "结束录音" else "语音输入",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                    )
                }

                // Analyze button
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { captureAndAnalyze() },
                        enabled = captureEnabled,
                        modifier = Modifier
                            .size(48.dp)
                            .background(
                                if (captureEnabled) MaterialTheme.colorScheme.primary
                                else Color.White.copy(alpha = 0.15f),
                                CircleShape,
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Send,
                            contentDescription = "开始分析",
                            tint = Color.White,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (state.analyzeLoading) "分析中" else "开始分析",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // Error panel
        if (state.analyzeError != null) {
            FeedbackPanel(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                title = "分析失败",
                message = state.analyzeError,
                tone = FeedbackTone.Error,
                actions = {
                    TextButton(onClick = { viewModel.analyzeScene(state.sceneImageBytes, voiceText) }) {
                        Text("重试")
                    }
                },
            )
        }

        // Loading overlay
        if (state.analyzeLoading) {
            LoadingOverlay(message = "正在理解你的空间...")
        }
    }
}

@Composable
private fun HomeTaskCard(
    title: String,
    summary: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String,
    onSecondary: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.14f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = summary,
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onPrimary) {
                    Text(primaryLabel)
                }
                TextButton(onClick = onSecondary) {
                    Text(secondaryLabel, color = Color.White)
                }
            }
        }
    }
}

private fun stageMessageForHome(stage: String): String = when (stage) {
    "uploading" -> "提交商品信息"
    "removing_bg" -> "识别商品主体"
    "multiview" -> "补全更多视角"
    "generating" -> "生成 3D 模型"
    "downloading" -> "整理模型文件"
    else -> "处理中"
}
