package com.trekkova.tk01

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.trekkova.tk01.core.CoreNavModule

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFC5CCA8)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "TREKKOVA // ${CoreNavModule.MODEL_CODE}",
                    color = Color(0xFF181D16),
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}
