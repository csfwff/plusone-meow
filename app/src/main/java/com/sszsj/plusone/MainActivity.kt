package com.sszsj.plusone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.sszsj.plusone.automation.web.WebViewSession
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.ui.AppNav
import com.sszsj.plusone.ui.theme.PlusOneTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ServiceLocator.init(applicationContext)
        // 诊断需要：允许 chrome://inspect 连上来，方便抓真实页面结构
        WebViewSession.enableWebViewDebugging()

        setContent {
            PlusOneTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppNav()
                }
            }
        }
    }
}
