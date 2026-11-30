package app.coursepilot.model

sealed interface OperationResult<out T> {
    data class Success<T>(val value: T) : OperationResult<T>
    data class Failure(val error: OperationError) : OperationResult<Nothing>
}

sealed class OperationError(val message: String) {
    data object NoNetwork : OperationError("当前没有可用网络")
    data object Timeout : OperationError("请求超时")
    data object SessionExpired : OperationError("登录已失效，需要重新登录")
    data object RateLimited : OperationError("请求过于频繁，已暂停")
    data class Http(val code: Int) : OperationError("服务返回 HTTP $code")
    data object Parse : OperationError("页面结构变化，无法解析")
    data object TeacherLocationUnavailable :
        OperationError("上游未提供教师坐标，只能使用本机定位")
    data object Unsupported : OperationError("首版不支持该类型")
    data class Unknown(val detail: String?) : OperationError("未知错误")
}
