package com.abrah.nightmare.newui.card

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.DeviceProbe
import com.abrah.nightmare.ModelSpec
import com.abrah.nightmare.R
import com.abrah.nightmare.RunOn
import com.abrah.nightmare.ui.MeasureTextStyle
import com.abrah.nightmare.ui.Radius
import com.abrah.nightmare.ui.studio

/**
 * ⭐⭐ 两张小卡片（上游 1.6.427，条目 16）：本机 NPU 的 HTP 版本，和当前流程模型的运行位置。
 *
 * ⚠ 规则对每种模型类型一致：**跑条上一张卡片就该打开点什么**。NPU 是本机的，所以它的卡片每个流程都有；
 * 运行位置的卡片只在有 Run on 可选的模型上出现（[com.abrah.nightmare.DitRoute.offered]，即 DiT 出图模型），
 * SD 1.5、SDXL、视频和音乐只有一条路可走，不显示。
 */
data class RunCards(
    val caps: DeviceProbe.Caps,
    /** ⭐ 流程里第一个有 Run on 可选的模型，按运行顺序；null 隐藏运行位置卡片。 */
    val spec: ModelSpec? = null,
    /** ⭐ [spec] 当前运行的位置（Auto 已解析，用 Models 卡片自己的话 [com.abrah.nightmare.ui.routeOf]）。 */
    val route: String = "",
    /** ⭐ 侧栏的设备弹窗 [com.abrah.nightmare.ui.DeviceSheet]。 */
    val onDevice: () -> Unit = {},
    val onRunOn: (ModelSpec, RunOn) -> Unit = { _, _ -> },
    /** ⚠ 应用在忙时为 false，同 Models 页的 Run on：运行位置卡片变暗且点不动。 */
    val canChoose: Boolean = true,
)

/** ⭐ "v79"，或本机没测出高通 NPU 时返回 null：不是高通，或芯片没有已知信息。 */
internal fun htpOf(caps: DeviceProbe.Caps): String? = if (caps.qualcomm && caps.known) "v${caps.arch}" else null

/** ⚠ 种子行里的一个条目，让一对卡片一起换行、绝不拆到两行。 */
@Composable
internal fun RunBarCards(cards: RunCards) {
    var choosing by remember(cards.spec?.id) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        BarCard(
            stringResource(R.string.bar_htp, htpOf(cards.caps) ?: stringResource(R.string.bar_htp_none)),
            onClickLabel = stringResource(R.string.device_title),
            onClick = cards.onDevice,
        )
        if (cards.spec != null) BarCard(
            cards.route,
            onClickLabel = stringResource(R.string.run_on_title, cards.spec.label),
            onClick = { choosing = true },
            enabled = cards.canChoose,
        )
    }
    // ⭐ 和 Models 页模型 ⋮ 弹窗是同一个。
    if (choosing && cards.spec != null) com.abrah.nightmare.ui.RunOnDialog(
        cards.spec, onPick = { cards.onRunOn(cards.spec, it) }, onDismiss = { choosing = false },
    )
}

/**
 * ⭐ 跑条卡片的外观（[com.abrah.nightmare.ui.MeasureTextStyle]：描边边、强调色文字）在种子行的高度。
 * ⚠ 不用 RAM 药丸那种无边框底：跑条卡片上那个底就是卡片自身颜色，两者读起来像没人会点的纯文本。
 */
@Composable
private fun BarCard(text: String, onClickLabel: String, onClick: () -> Unit, enabled: Boolean = true) {
    val shape = RoundedCornerShape(Radius.badge)
    Row(
        Modifier.alpha(if (enabled) 1f else 0.38f)
            .heightIn(min = 28.dp)
            .clip(shape)
            .border(1.dp, MaterialTheme.studio.controlBorder, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MeasureTextStyle, color = MaterialTheme.studio.accentText, maxLines = 1, softWrap = false)
    }
}
