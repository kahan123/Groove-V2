package com.groove.music.lab

import androidx.compose.runtime.Composable
import com.groove.music.ui.GrooveApp
import com.groove.music.ui.MainViewModel

@Composable
fun GrooveLabApp(mainViewModel: MainViewModel) {
    GrooveApp(mainViewModel = mainViewModel)
}
