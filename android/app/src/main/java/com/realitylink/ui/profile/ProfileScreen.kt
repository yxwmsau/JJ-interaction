package com.realitylink.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.FeedbackPanel
import com.realitylink.ui.components.FeedbackTone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    var nickname by remember(state.nickname) { mutableStateOf(state.nickname) }
    var preferredStyle by remember(state.preferredStyle) { mutableStateOf(state.preferredStyle) }
    var preferredCategory by remember(state.preferredCategory) { mutableStateOf(state.preferredCategory) }
    var budgetMin by remember(state.budgetMin) { mutableStateOf(state.budgetMin?.toString() ?: "") }
    var budgetMax by remember(state.budgetMax) { mutableStateOf(state.budgetMax?.toString() ?: "") }
    val nicknameTrimmed = nickname.trim()
    val preferredStyleTrimmed = preferredStyle.trim()
    val preferredCategoryTrimmed = preferredCategory.trim()
    val budgetMinValue = budgetMin.toDoubleOrNull()
    val budgetMaxValue = budgetMax.toDoubleOrNull()
    val nicknameValid = nicknameTrimmed.length in 2..20
    val budgetValid =
        (budgetMin.isBlank() || (budgetMinValue != null && budgetMinValue >= 0.0)) &&
            (budgetMax.isBlank() || (budgetMaxValue != null && budgetMaxValue >= 0.0)) &&
            (budgetMinValue == null || budgetMaxValue == null || budgetMinValue <= budgetMaxValue)
    val hasChanges =
        nicknameTrimmed != state.nickname ||
            preferredStyleTrimmed != state.preferredStyle ||
            preferredCategoryTrimmed != state.preferredCategory ||
            budgetMin != (state.budgetMin?.toString() ?: "") ||
            budgetMax != (state.budgetMax?.toString() ?: "")
    val helperMessage = when {
        !nicknameValid -> "昵称长度需为 2-20 位。"
        !budgetValid -> "预算需要是非负数字，且下限不能大于上限。"
        hasChanges -> "资料有变更，保存后新的推荐会优先参考这些偏好。"
        else -> "这些资料会影响推荐排序、历史回填和后续快捷筛选。"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("个性化信息") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("你的偏好会直接影响后续推荐", style = MaterialTheme.typography.titleSmall)
                    Text(
                        helperMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text("账号：${state.username}", style = MaterialTheme.typography.bodyMedium)

            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text("昵称") },
                supportingText = { Text("2-20 位，建议和历史记录中的身份保持一致") },
                isError = nickname.isNotBlank() && !nicknameValid,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = preferredStyle,
                onValueChange = { preferredStyle = it },
                label = { Text("偏好风格") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = preferredCategory,
                onValueChange = { preferredCategory = it },
                label = { Text("偏好品类") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = budgetMin,
                onValueChange = { budgetMin = it },
                label = { Text("预算下限") },
                supportingText = { Text("可留空；填写时请输入非负数字") },
                isError = budgetMin.isNotBlank() && budgetMinValue == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = budgetMax,
                onValueChange = { budgetMax = it },
                label = { Text("预算上限") },
                supportingText = { Text("若填写，需大于等于预算下限") },
                isError = budgetMax.isNotBlank() && (budgetMaxValue == null || !budgetValid),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            if (!budgetValid) {
                FeedbackPanel(
                    title = "预算信息有误",
                    message = "预算范围无效，请检查数值格式和上下限关系。",
                    tone = FeedbackTone.Error,
                )
            }

            if (!state.authError.isNullOrBlank()) {
                FeedbackPanel(
                    title = "资料更新失败",
                    message = state.authError.orEmpty(),
                    tone = FeedbackTone.Error,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    viewModel.updateProfile(
                        nickname = nicknameTrimmed,
                        preferredStyle = preferredStyleTrimmed,
                        preferredCategory = preferredCategoryTrimmed,
                        budgetMin = budgetMinValue,
                        budgetMax = budgetMaxValue,
                    )
                },
                enabled = !state.authLoading && nicknameValid && budgetValid && hasChanges,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.authLoading) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                } else {
                    Text("保存资料")
                }
            }

            if (hasChanges) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = {
                            nickname = state.nickname
                            preferredStyle = state.preferredStyle
                            preferredCategory = state.preferredCategory
                            budgetMin = state.budgetMin?.toString() ?: ""
                            budgetMax = state.budgetMax?.toString() ?: ""
                        },
                    ) {
                        Text("恢复当前资料")
                    }
                }
            }
        }
    }
}
