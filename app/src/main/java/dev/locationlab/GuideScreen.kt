package dev.locationlab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 教学页：把主界面上省掉的说明都收在这里。 */
@Composable
internal fun GuideScreen(onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Glass.Page)) {
        Box(Modifier.fillMaxWidth().height(320.dp).background(Glass.ambient))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
            GlassTopBar("使用说明", "三步上手 · 参数怎么填 · 后台怎么保活") {
                TextButton(onClose) { Text("完成", color = Glass.Tint, fontSize = 14.sp) }
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ContentCard(title = "三步上手") {
                    Step(1, "把本应用设为「模拟位置信息应用」")
                    Caption("开发者选项 → 选择模拟位置信息应用 → Liberun")
                    Step(2, "在地图上点两个弯道圆心")
                    Caption("主界面点「选弯心」，放大到操场，点一端半圆的圆心，再点对面半圆的圆心")
                    Step(3, "确认轨迹后开始计圈")
                    Caption("蓝线贴合跑道就点「开始计圈」，之后进入计圈页，地图会实时跟着走")
                }

                ContentCard(title = "参数怎么填") {
                    Caption("单圈长度：标准 400 米场地填 400；小场地填 200 / 250 / 300")
                    Caption("半径：留空自动；蓝线比跑道大就填小一点（标准场约 36.5）")
                    Caption("直道：留空按两点距离；填了就以你填的为准（标准场内圈约 84.4）")
                    Caption("弯道形状：1.0 是正半圆，1.1 更尖长，0.9 更扁")
                    Caption("配速：分钟/公里，例如 6:30；改完参数会立刻重画蓝线")
                }

                ContentCard(title = "后台保持运行") {
                    Caption("① 主界面「后台保活」→ 允许电池优化白名单")
                    Caption("② 设置 → 电池 → 应用启动管理 → 本应用改为「手动管理」，三个开关都打开")
                    Caption("③ 最近任务里给本应用加锁")
                    Caption("进程被系统回收后，会按上次的跑道和配速自动续跑")
                }

                ContentCard(title = "说明") {
                    Caption("注入期间，本机所有 App 读到的定位都是这条跑道；停止后自动清理测试源，恢复真实定位。")
                    Caption("建议只在自有设备、自有测试场景使用。")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun Step(index: Int, text: String) {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(
            Modifier
                .size(22.dp)
                .background(Glass.Tint, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            Text("$index", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Glass.Label)
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, fontSize = 12.sp, color = Glass.SecondaryLabel, modifier = Modifier.padding(start = 32.dp, top = 2.dp))
}


