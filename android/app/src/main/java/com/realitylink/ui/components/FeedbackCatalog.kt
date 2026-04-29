package com.realitylink.ui.components

data class FeedbackCopy(
    val title: String,
    val message: String,
    val tone: FeedbackTone = FeedbackTone.Error,
)

fun resolveSearchFeedback(message: String): FeedbackCopy {
    val raw = message.trim()
    val lower = raw.lowercase()
    return when {
        lower.contains("timeout") || lower.contains("timed out") || lower.contains("超时") -> FeedbackCopy(
            title = "检索超时",
            message = "当前商品源响应较慢。你可以稍后重试，或换一个更短、更明确的关键词。",
        )

        lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") || lower.contains("forbidden") -> FeedbackCopy(
            title = "检索权限异常",
            message = "当前登录状态可能已失效。建议返回首页重新登录，或稍后再试。",
        )

        lower.contains("500") || lower.contains("502") || lower.contains("503") || lower.contains("server") -> FeedbackCopy(
            title = "检索服务暂时不可用",
            message = "服务端暂时没有正确响应。你可以先修改关键词，或稍后再试。",
        )

        else -> FeedbackCopy(
            title = "检索失败",
            message = if (raw.isNotBlank()) raw else "当前暂时无法完成商品检索，请稍后重试。",
        )
    }
}

fun resolveArFeedback(error: String?, hint: String?): FeedbackCopy? {
    val rawError = error?.trim().orEmpty()
    if (rawError.isNotBlank()) {
        val lower = rawError.lowercase()
        return when {
            lower.contains("权限") || lower.contains("camera") -> FeedbackCopy(
                title = "缺少相机权限",
                message = "AR 预览需要相机权限。请先授权，再重新检测或启动 AR。",
            )

            lower.contains("不支持") || lower.contains("arcore") || lower.contains("真机") -> FeedbackCopy(
                title = "当前设备暂不支持 AR",
                message = "建议改用支持 ARCore 的真机；如果你只是想继续导购流程，也可以直接跳过 AR 进入下单。",
            )

            else -> FeedbackCopy(
                title = "AR 预览暂时不可用",
                message = rawError,
            )
        }
    }

    val rawHint = hint?.trim().orEmpty()
    if (rawHint.isNotBlank()) {
        return FeedbackCopy(
            title = "已从 AR 返回",
            message = rawHint,
            tone = FeedbackTone.Info,
        )
    }

    return null
}

fun resolveAgentFeedback(status: String, message: String?): FeedbackCopy? {
    val raw = message?.trim().orEmpty()
    val lower = raw.lowercase()
    return when (status) {
        "failed" -> when {
            lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") -> FeedbackCopy(
                title = "自动检索权限异常",
                message = "代理访问平台时遇到了权限限制。你可以稍后重试，或直接使用手动平台入口继续。",
            )

            lower.contains("500") || lower.contains("502") || lower.contains("503") || lower.contains("http") -> FeedbackCopy(
                title = "自动检索服务暂时不可用",
                message = "后端暂时没有正确响应。你可以重新执行代理，或先改用手动入口继续挑选同款。",
            )

            lower.contains("timeout") || lower.contains("超时") -> FeedbackCopy(
                title = "自动检索超时",
                message = "平台响应较慢。建议稍后重试，或先使用手动入口继续。",
            )

            else -> FeedbackCopy(
                title = "自动同款检索失败",
                message = if (raw.isNotBlank()) raw else "当前代理没有顺利完成，但这不会影响你继续使用手动入口。",
            )
        }

        "waiting_confirmation" -> FeedbackCopy(
            title = "等待你的确认",
            message = if (raw.isNotBlank()) raw else "系统已经停在确认点，只有你继续确认后才会往下执行。",
            tone = FeedbackTone.Info,
        )

        "completed" -> FeedbackCopy(
            title = "自动同款检索已完成",
            message = if (raw.isNotBlank()) raw else "结果已经返回。你可以返回首页开始新一轮导购，或回到 AR 再确认效果。",
            tone = FeedbackTone.Success,
        )

        else -> null
    }
}