package com.ai2sheet.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.ai2sheet.app.ui.AppShell
import com.ai2sheet.app.ui.nav.NavState
import com.ai2sheet.app.ui.theme.Ai2SheetTheme

class MainActivity : ComponentActivity() {

    private val navState = NavState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Ai2SheetTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppShell(navState = navState)
                }
            }
        }
    }
}
