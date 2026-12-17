package com.mercury.yktwx.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mercury.yktwx.data.PreferencesFailure
import com.mercury.yktwx.shared.resources.Res
import com.mercury.yktwx.shared.resources.ic_launcher_foreground
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun PreferencesEntry(failure: PreferencesFailure?, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface).testTag("preferences-entry").safeDrawingPadding(),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().weight(1f)
            .padding(24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (failure == null) Image(painterResource(Res.drawable.ic_launcher_foreground),
                contentDescription = null, modifier = Modifier.size(108.dp))
            else Text(failure.detail, textAlign = TextAlign.Center)
        }
    }
}
