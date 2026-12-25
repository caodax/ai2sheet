package com.ai2sheet.app.ui.nav

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.ui.graphics.vector.ImageVector
import com.ai2sheet.app.R

/**
 * 四个顶层页：扒谱 / 谱面 / 编辑 / 我的
 * 路由固定为 record / sheet / edit / mine，默认落地「扒谱」。
 */
enum class AppRoute(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    Record("record", R.string.nav_record, Icons.Filled.Mic, Icons.Outlined.Mic),
    Sheet("sheet", R.string.nav_sheet, Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic),
    Edit("edit", R.string.nav_edit, Icons.Filled.Edit, Icons.Outlined.Edit),
    Mine("mine", R.string.nav_mine, Icons.Filled.Person, Icons.Outlined.Person);

    companion object {
        val default: AppRoute = Record
        fun fromRoute(route: String?): AppRoute = entries.firstOrNull { it.route == route } ?: default
    }
}
