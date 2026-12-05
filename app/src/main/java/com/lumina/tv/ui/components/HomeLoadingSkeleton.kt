package com.lumina.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.theme.Ink
import com.lumina.tv.ui.theme.TextSub

/** Immediately drawable while local session restoration or home rows are still loading. */
@Composable
internal fun HomeLoadingSkeleton() {
    Column(Modifier.fillMaxSize().background(Ink).padding(40.dp)) {
        Text("正在读取影库…", color = TextSub,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(12.dp)).background(MediaPlaceholderColor))
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(5) {
                Box(Modifier.weight(1f).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
                    .background(MediaPlaceholderColor))
            }
        }
    }
}
