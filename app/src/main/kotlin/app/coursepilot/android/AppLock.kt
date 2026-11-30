package app.coursepilot.android.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.coursepilot.android.R
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * UI-only biometric gate. It never blocks foreground services that were already
 * authorized, and it refuses to pretend a device credential is a biometric.
 */
@Composable
fun AppLockGate(
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val owner = LocalLifecycleOwner.current
    var unlocked by remember(enabled) { mutableStateOf(false) }
    var prompting by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    fun authenticate() {
        if (prompting || unlocked) return
        error = null
        val host = activity
        if (host == null) {
            error = "无法获取 Activity，应用锁不可用"
            return
        }
        val manager = context.getSystemService(Context.BIOMETRIC_SERVICE) as? BiometricManager
        val available = manager != null && if (Build.VERSION.SDK_INT >= 30) {
            manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
        } else {
            manager.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        }
        if (!available) {
            error = "设备未设置强生物识别，无法解锁"
            return
        }
        prompting = true
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                prompting = false
                unlocked = true
                error = null
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
                error = errString.toString().ifBlank { "生物识别未通过" }
                if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    unlocked = false
                }
            }

            override fun onAuthenticationFailed() {
                error = "未能识别，请重试"
            }
        }
        val prompt = BiometricPrompt.Builder(host)
            .setTitle(context.getString(R.string.unlock_app, context.getString(R.string.app_name)))
            .setSubtitle("使用设备上的强生物识别")
            .setNegativeButton("取消", ContextCompat.getMainExecutor(context)) { _, _ ->
                prompting = false
                error = "已取消"
            }
            .build()
        prompt.authenticate(android.os.CancellationSignal(), ContextCompat.getMainExecutor(context), callback)
    }

    DisposableEffect(owner, enabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && enabled && !prompting) {
                unlocked = false
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(enabled, unlocked, retry) {
        if (enabled && !unlocked) authenticate()
    }

    if (unlocked) {
        content()
    } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Card(modifier = Modifier.padding(24.dp)) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("应用已锁定", style = MiuixTheme.textStyles.title3)
                    Text("需要生物识别才能查看账号、课程与学习数据。后台服务不受影响。", style = MiuixTheme.textStyles.body2)
                    error?.let {
                        Text(it, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error)
                    }
                    if (error?.contains("未设置") == true) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_BIOMETRIC_ENROLL,
                                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        ) { Text("打开生物识别设置") }
                    }
                    Button(
                        onClick = { retry += 1 },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) { Text("解锁") }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
