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
                message = "建议改用支持 ARCore 的真机；如果你只是想继续导购流程，也可以直接跳过 AR 进入商品确认。",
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
                title = "商品确认暂时不可用",
                message = "当前商品页跳转遇到权限限制。你可以稍后重试，或返回推荐页重新选择商品。",
            )

            lower.contains("500") || lower.contains("502") || lower.contains("503") || lower.contains("http") -> FeedbackCopy(
                title = "商品确认暂时不可用",
                message = "服务端暂时没有正确响应。你可以稍后重试，或返回推荐页重新选择商品。",
            )

            lower.contains("timeout") || lower.contains("超时") -> FeedbackCopy(
                title = "商品确认超时",
                message = "商品页响应较慢。建议稍后重试，或返回推荐页重新选择商品。",
            )

            else -> FeedbackCopy(
                title = "商品确认失败",
                message = if (raw.isNotBlank()) raw else "当前商品确认没有顺利完成，请返回推荐页重新选择商品。",
            )
        }

        "waiting_confirmation" -> FeedbackCopy(
            title = "等待你的确认",
            message = if (raw.isNotBlank()) raw else "请打开原商品页复核商品信息后再继续。",
            tone = FeedbackTone.Info,
        )

        "completed" -> FeedbackCopy(
            title = "商品确认已完成",
            message = if (raw.isNotBlank()) raw else "你可以返回首页开始新一轮导购，或回到 AR 再确认效果。",
            tone = FeedbackTone.Success,
        )

        else -> null
    }
}
