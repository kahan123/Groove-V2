package com.groove.music.ui.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.groove.music.R

/** The Groove logo (same as the launcher icon and the Windows app). */
@Composable
fun GrooveLogo(modifier: Modifier = Modifier, size: Dp = 32.dp, contentDescription: String? = null) {
    Image(painterResource(R.drawable.groove_logo), contentDescription = contentDescription, modifier = modifier.size(size))
}
