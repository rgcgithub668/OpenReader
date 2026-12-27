package com.openreader.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.openreader.app.ui.OpenReaderApp
import com.openreader.app.ui.theme.OpenReaderTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OpenReaderTheme {
                OpenReaderApp()
            }
        }
    }
}
