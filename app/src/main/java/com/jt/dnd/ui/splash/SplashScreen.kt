package com.jt.dnd.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jt.dnd.R
import com.jt.dnd.ui.theme.CharcoalBlack
import com.jt.dnd.ui.theme.Gold
import com.jt.dnd.ui.theme.ParchmentDark
import kotlinx.coroutines.delay

/**
 * The launch splash: a brief dark-slate brand moment — the golden d20 and
 * the wordmark centered, the attribution line at the bottom — that fades
 * out after [SPLASH_TOTAL_MS] and hands the table to the nav host (which
 * then decides between onboarding and the library). Pure presentation: it
 * owns no state beyond its own fade.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        alpha.animateTo(1f, tween(SPLASH_FADE_IN_MS))
        delay(SPLASH_TOTAL_MS - SPLASH_FADE_IN_MS)
        alpha.animateTo(0f, tween(SPLASH_FADE_OUT_MS))
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CharcoalBlack)
            .alpha(alpha.value),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.ic_d20),
                contentDescription = "Dharma & Dice",
                modifier = Modifier.size(SPLASH_LOGO_SIZE),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "DHARMA & DICE",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 3.sp,
                ),
                color = Gold,
            )
        }
        Text(
            "Powered by Sarvam AI & Gemini",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 40.dp),
            style = MaterialTheme.typography.labelMedium,
            color = ParchmentDark,
        )
    }
}

private const val SPLASH_TOTAL_MS = 1_500L
private const val SPLASH_FADE_IN_MS = 260
private const val SPLASH_FADE_OUT_MS = 320
private val SPLASH_LOGO_SIZE = 128.dp
