package com.realitylink.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.realitylink.ui.FlowState
import com.realitylink.ui.SharedFlowViewModel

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("个性化信息") },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBack() }) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("账号：${state.username}", style = MaterialTheme.typography.bodyMedium)

            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text("昵称") },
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
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = budgetMax,
                onValueChange = { budgetMax = it },
                label = { Text("预算上限") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            if (!state.authError.isNullOrBlank()) {
                Text(state.authError ?: "", color = MaterialTheme.colorScheme.error)
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    viewModel.updateProfile(
                        nickname = nickname,
                        preferredStyle = preferredStyle,
                        preferredCategory = preferredCategory,
                        budgetMin = budgetMin.toDoubleOrNull(),
                        budgetMax = budgetMax.toDoubleOrNull(),
                    )
                },
                enabled = !state.authLoading && nickname.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.authLoading) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                } else {
                    Text("保存资料")
                }
            }
        }
    }
}
