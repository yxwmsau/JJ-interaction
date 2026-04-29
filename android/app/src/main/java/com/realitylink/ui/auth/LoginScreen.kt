package com.realitylink.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel
import com.realitylink.ui.components.FeedbackPanel
import com.realitylink.ui.components.FeedbackTone

private val STYLE_OPTIONS = listOf("现代简约", "北欧", "轻奢", "原木", "工业")
private val CATEGORY_OPTIONS = listOf("沙发", "落地灯", "茶几", "餐桌", "收纳柜")

private data class PasswordRule(
    val text: String,
    val ok: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginScreen(
    state: FlowState,
    viewModel: SharedFlowViewModel,
) {
    val context = LocalContext.current
    var isRegister by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirmPassword by remember { mutableStateOf(false) }
    var nickname by remember { mutableStateOf("") }
    var preferredStyle by remember { mutableStateOf(STYLE_OPTIONS.first()) }
    var preferredCategory by remember { mutableStateOf(CATEGORY_OPTIONS.first()) }
    var budgetMinText by remember { mutableStateOf("") }
    var budgetMaxText by remember { mutableStateOf("") }

    val usernameTrimmed = username.trim()
    val nicknameTrimmed = nickname.trim()
    val passwordRules = listOf(
        PasswordRule("8-20位", password.length in 8..20),
        PasswordRule("包含大写字母", password.any { it.isUpperCase() }),
        PasswordRule("包含小写字母", password.any { it.isLowerCase() }),
        PasswordRule("包含数字", password.any { it.isDigit() }),
        PasswordRule("包含特殊字符", password.any { !it.isLetterOrDigit() }),
        PasswordRule("首尾不能有空格", password == password.trim()),
    )

    val usernameOk = Regex("^[A-Za-z0-9_]{4,20}$").matches(usernameTrimmed)
    val nicknameOk = !isRegister || nicknameTrimmed.length in 2..20
    val passwordOk = passwordRules.all { it.ok }
    val passwordConfirmOk = !isRegister || (confirmPassword.isNotBlank() && confirmPassword == password)
    val budgetMin = budgetMinText.toDoubleOrNull()
    val budgetMax = budgetMaxText.toDoubleOrNull()
    val budgetOk = !isRegister || (
        (budgetMinText.isBlank() || (budgetMin != null && budgetMin >= 0.0)) &&
            (budgetMaxText.isBlank() || (budgetMax != null && budgetMax >= 0.0)) &&
            (budgetMin == null || budgetMax == null || budgetMin <= budgetMax)
        )

    val formOk = if (isRegister) {
        usernameOk && passwordOk && passwordConfirmOk && nicknameOk && budgetOk
    } else {
        usernameTrimmed.isNotBlank() && password.isNotBlank()
    }

    val helperMessage = when {
        isRegister && !usernameOk -> "用户名需为4-20位，仅支持字母、数字、下划线"
        isRegister && !passwordOk -> "请先满足全部密码要求"
        isRegister && !passwordConfirmOk -> "两次密码输入不一致"
        isRegister && !nicknameOk -> "昵称长度需为2-20位"
        isRegister && !budgetOk -> "预算请输入有效数字，且下限不能大于上限"
        else -> ""
    }

    val passwordVisual = if (showPassword) VisualTransformation.None else PasswordVisualTransformation()
    val confirmPasswordVisual = if (showConfirmPassword) VisualTransformation.None else PasswordVisualTransformation()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Top,
    ) {
        Spacer(modifier = Modifier.height(36.dp))
        Text(
            text = if (isRegister) "创建账号" else "欢迎回来",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "登录后可保存个性化偏好与历史记录",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(20.dp))

        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("用户名") },
            supportingText = {
                Text("4-20位，仅支持字母/数字/下划线")
            },
            isError = isRegister && username.isNotBlank() && !usernameOk,
            singleLine = true,
        )

        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("密码") },
            visualTransformation = passwordVisual,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            supportingText = {
                if (!isRegister) {
                    Text("建议使用高强度密码以保护账号安全")
                }
            },
            singleLine = true,
        )
        TextButton(onClick = { showPassword = !showPassword }) {
            Text(if (showPassword) "隐藏密码" else "显示密码")
        }

        if (isRegister) {
            passwordRules.forEach { rule ->
                Text(
                    text = "${if (rule.ok) "[通过]" else "[未通过]"} ${rule.text}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (rule.ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("确认密码") },
                visualTransformation = confirmPasswordVisual,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = confirmPassword.isNotBlank() && !passwordConfirmOk,
                singleLine = true,
            )
            TextButton(onClick = { showConfirmPassword = !showConfirmPassword }) {
                Text(if (showConfirmPassword) "隐藏确认密码" else "显示确认密码")
            }

            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("昵称") },
                supportingText = { Text("2-20位，建议使用真实可识别昵称") },
                isError = nickname.isNotBlank() && !nicknameOk,
                singleLine = true,
            )

            Spacer(modifier = Modifier.height(12.dp))
            Text("偏好风格", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                STYLE_OPTIONS.forEach { option ->
                    FilterChip(
                        selected = preferredStyle == option,
                        onClick = { preferredStyle = option },
                        label = { Text(option) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text("偏好品类", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CATEGORY_OPTIONS.forEach { option ->
                    FilterChip(
                        selected = preferredCategory == option,
                        onClick = { preferredCategory = option },
                        label = { Text(option) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = budgetMinText,
                    onValueChange = { budgetMinText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("预算下限") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = budgetMaxText,
                    onValueChange = { budgetMaxText = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("预算上限") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }
            Text(
                text = "预算可选填，若填写需为非负数字且下限不大于上限",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (helperMessage.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            FeedbackPanel(
                title = "请先修正表单信息",
                message = helperMessage,
                tone = FeedbackTone.Error,
            )
        }

        if (!state.authError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            FeedbackPanel(
                title = if (isRegister) "注册失败" else "登录失败",
                message = state.authError.orEmpty(),
                tone = FeedbackTone.Error,
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = {
                if (isRegister) {
                    viewModel.register(
                        context = context,
                        username = usernameTrimmed,
                        password = password,
                        nickname = nicknameTrimmed.ifBlank { usernameTrimmed },
                        preferredStyle = preferredStyle,
                        preferredCategory = preferredCategory,
                        budgetMin = budgetMin,
                        budgetMax = budgetMax,
                    )
                } else {
                    viewModel.login(context, usernameTrimmed, password)
                }
            },
            enabled = !state.authLoading && formOk,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.authLoading) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            } else {
                Text(if (isRegister) "注册并进入" else "登录")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "温馨提示：请勿与其他平台复用同一密码，建议定期更新。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        TextButton(onClick = { isRegister = !isRegister }) {
            Text(if (isRegister) "已有账号？去登录" else "没有账号？去注册")
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
