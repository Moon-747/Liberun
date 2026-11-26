package dev.locationlab

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Liquid Glass 视觉层（按 liquid-glass-skill 的规则落到 Compose）：
 *  1) 两层模型：内容层是不透明卡片，玻璃只出现在功能层（顶部栏 / 悬浮操作），不给卡片磨砂；
 *  2) 玻璃 = 半透明着色 + 模糊 + 边缘高光（rim：左上最亮、两侧很淡、右下再亮一档），
 *     不做"1px 均匀白边"那种假玻璃；
 *  3) 环境底色必须有渐变，否则玻璃只会读成灰块；
 *  4) 字重只用 Regular / Medium / SemiBold，最小 11sp，标题靠字号/字重/颜色分级，不加框线；
 *  5) 分隔用 12% 不透明度的发丝线，不用 1px 灰边；
 *  6) 每条栏里只有一个彩色元素（主操作），其余保持中性；
 *  7) 可点区域 ≥ 44dp，且都有按压态（Material3 自带 ripple）。
 */

internal object Glass {
    val Page = Color(0xFFF2F3F7)
    val Card = Color(0xFFFFFFFF)
    val Label = Color(0xFF16181D)
    val SecondaryLabel = Color(0xFF5B6069)
    val TertiaryLabel = Color(0xFF8B9099)
    val Separator = Color(0x1F000000)
    val Tint = Color(0xFF2F5BD8)

    /** 环境底色：内容层保持浅灰，只有顶部一段渐变给玻璃"吃"。 */
    val ambient = Brush.linearGradient(
        colors = listOf(
            Color(0xFFDCE6FF),
            Color(0xFFE8DCFA),
            Color(0xFFF2F3F7),
            Color(0xFFF2F3F7),
        ),
        start = Offset.Zero,
        end = Offset(900f, 1100f),
    )

    /** rim：左上亮 → 两侧淡 → 右下回亮。 */
    val rim = Brush.linearGradient(
        colors = listOf(
            Color(0xCCFFFFFF),
            Color(0x33FFFFFF),
            Color(0x66FFFFFF),
        ),
        start = Offset.Zero,
        end = Offset(520f, 520f),
    )
}

/** 顶部玻璃栏：内容从它下面滚过去，它自己保持悬浮。 */
@Composable
internal fun GlassTopBar(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(26.dp)
    Box(modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box(
            (if (hazeState != null) {
                Modifier.hazeEffect(state = hazeState) {
                    blurRadius = 26.dp
                    noiseFactor = 0.06f
                }
            } else {
                Modifier
            })
                .fillMaxWidth()
                .shadow(18.dp, shape, ambientColor = Color(0x33335BCC), spotColor = Color(0x33335BCC))
                .clip(shape)
                .background(
                    Brush.verticalGradient(listOf(Color(0xB8FFFFFF), Color(0x8AFFFFFF))),
                )
                .border(1.dp, Glass.rim, shape),
        ) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Glass.Label,
                    )
                    if (subtitle != null) {
                        Text(subtitle, fontSize = 13.sp, color = Glass.SecondaryLabel)
                    }
                }
                action?.invoke()
            }
        }
    }
}

/** 内容层卡片：不透明、圆角、发丝分隔，不做玻璃。 */
@Composable
internal fun ContentCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    caption: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = Glass.Card,
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            if (title != null) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Glass.Label)
            }
            if (caption != null) {
                Text(caption, fontSize = 12.sp, color = Glass.TertiaryLabel)
                Spacer(Modifier.height(6.dp))
            }
            content()
        }
    }
}

/** 发丝分隔线：0.6dp、12% 黑。 */
@Composable
internal fun Hairline(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(0.6.dp)
            .background(Glass.Separator),
    )
}

/** 悬浮玻璃操作条：只放一个主操作，其余中性。 */
@Composable
internal fun GlassActionBar(
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    primaryEnabled: Boolean = true,
    height: Dp = 56.dp,
) {
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.padding(16.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(height)
                .shadow(16.dp, shape, ambientColor = Color(0x2E335BCC), spotColor = Color(0x2E335BCC))
                .clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xC2FFFFFF), Color(0x8FFFFFFF))))
                .border(1.dp, Glass.rim, shape)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Button(
                onClick = onPrimary,
                enabled = primaryEnabled,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.weight(1.4f).height(44.dp),
            ) {
                Text(primaryLabel, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            if (secondaryLabel != null && onSecondary != null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onSecondary,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.weight(1f).height(44.dp),
                ) {
                    Text(secondaryLabel, fontSize = 14.sp, color = Glass.SecondaryLabel)
                }
            }
        }
    }
}

/** 滚动边缘渐隐：内容滚到玻璃栏下方时溶解掉。 */
@Composable
internal fun ScrollEdgeFade(modifier: Modifier = Modifier, height: Dp = 32.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    listOf(Glass.Page, Glass.Page.copy(alpha = 0.65f), Color(0x00F2F3F7)),
                ),
            ),
    )
}

/** 胶囊快捷入口：中性背景 + 左侧标题，右侧不放彩色。 */
@Composable
internal fun CapsuleEntry(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Surface(
        onClick = onClick,
        shape = shape,
        color = Color(0xFFF7F8FB),
        modifier = modifier.height(48.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Glass.Label)
        }
    }
}






